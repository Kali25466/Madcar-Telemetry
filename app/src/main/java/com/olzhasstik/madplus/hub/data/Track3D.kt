package com.olzhasstik.madplus.hub.data

import android.content.Context
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Oyun mesh'inden cikarilmis sade pist seridi: sadece asfalt kenarlari + kerb isaretleri.
 * Metre cinsinden, 2D pist cizgisiyle ayni yonde (x saga, z asagi), pist merkezi 0,0.
 * assets/track3d/<trackId>.json -> {"n":..,"pts":[[lx,lz,rx,rz,y,kerb],..]} kerb: 1=sol, 2=sag, 3=ikisi
 */
/** Sade pit binasi: dondurulmus kutu (merkez, boyut, aci derece, taban ve yukseklik). */
class PitBox(val x: Float, val z: Float, val w: Float, val d: Float, val angDeg: Float, val y: Float, val h: Float)

/** Pit seridi: orta cizgi noktalari (m), genislik ve yukseklik. */
class PitLane(val x: FloatArray, val z: FloatArray, val w: Float, val y: Float)

class Track3D(
    val n: Int,
    val lx: FloatArray,
    val lz: FloatArray,
    val rx: FloatArray,
    val rz: FloatArray,
    val y: FloatArray,
    val kerb: IntArray,
    val pitLane: PitLane? = null,
    val pitBoxes: List<PitBox> = emptyList(),
) {
    /** Merkezden en uzak nokta (m); ekrana sigdirmak icin. */
    val radius: Float
    val maxY: Float

    init {
        var r = 1f
        var my = 0f
        for (i in 0 until n) {
            r = max(r, hypot(lx[i], lz[i]))
            r = max(r, hypot(rx[i], rz[i]))
            my = max(my, y[i])
        }
        radius = r
        maxY = my
    }
}

/** 3D gorunumu olan pistler (mesh'ten uretilenler). */
private val TRACKS_WITH_3D = setOf(
    "barcelona", "bathurst", "budapest", "castellet", "hockenheim", "imola", "interlagos",
    "laguna-seca", "melbourne", "montreal", "monza", "nurburgring", "portimao", "qatar",
    "road-atlanta", "shanghai", "silverstone", "spa", "suzuka", "zandvoort",
)

object Track3DStore {
    private val cache = ConcurrentHashMap<String, Track3D>()

    fun available(trackId: String): Boolean = trackId in TRACKS_WITH_3D

    /** Bloklayan okuma; IO thread'inde cagir. Dosya yoksa/bozuksa null. */
    fun load(context: Context, trackId: String): Track3D? {
        if (!available(trackId)) return null
        cache[trackId]?.let { return it }
        val text = context.assets.open("track3d/$trackId.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val pts = root.getJSONArray("pts")
        val n = pts.length()
        if (n < 8) return null
        val lx = FloatArray(n); val lz = FloatArray(n); val rx = FloatArray(n); val rz = FloatArray(n)
        val y = FloatArray(n); val kerb = IntArray(n)
        for (i in 0 until n) {
            val p = pts.getJSONArray(i)
            lx[i] = p.getDouble(0).toFloat(); lz[i] = p.getDouble(1).toFloat()
            rx[i] = p.getDouble(2).toFloat(); rz[i] = p.getDouble(3).toFloat()
            y[i] = p.getDouble(4).toFloat(); kerb[i] = p.getInt(5)
        }
        var lane: PitLane? = null
        val boxes = ArrayList<PitBox>()
        root.optJSONObject("pit")?.let { pit ->
            pit.optJSONObject("lane")?.let { l ->
                val lp = l.getJSONArray("pts")
                if (lp.length() >= 2) {
                    lane = PitLane(
                        FloatArray(lp.length()) { lp.getJSONArray(it).getDouble(0).toFloat() },
                        FloatArray(lp.length()) { lp.getJSONArray(it).getDouble(1).toFloat() },
                        l.getDouble("w").toFloat(), l.getDouble("y").toFloat(),
                    )
                }
            }
            pit.optJSONArray("bld")?.let { b ->
                for (i in 0 until b.length()) {
                    val o = b.getJSONObject(i)
                    boxes.add(PitBox(o.getDouble("x").toFloat(), o.getDouble("z").toFloat(), o.getDouble("w").toFloat(),
                        o.getDouble("d").toFloat(), o.getDouble("a").toFloat(), o.getDouble("y").toFloat(), o.getDouble("h").toFloat()))
                }
            }
        }
        return Track3D(n, lx, lz, rx, rz, y, kerb, lane, boxes).also { cache[trackId] = it }
    }
}

/**
 * Cizim icin hazir parcalar: her biri 4 kose (x,z,y), renk turu ve ait oldugu ornek indeksi.
 * kind: 0 asfalt, 1 kerb kirmizi, 2 kerb beyaz, 3 kenar lazer cizgisi (ilk iki kose cizgi ucu). Bir kez uretilir, her karede sadece donusturulur.
 */
class Track3DScene(val t: Track3D) {
    val count: Int
    val corners: FloatArray      // count * 12
    val kind: IntArray
    val sample: IntArray
    val heightFrac: FloatArray   // 0..1, asfalt golgelendirme icin
    val mx: FloatArray           // orta cizgi (neon cizgi icin)
    val mz: FloatArray
    val my: FloatArray

    init {
        val n = t.n
        var kerbSegs = 0
        for (i in 0 until n) { if (t.kerb[i] and 1 != 0) kerbSegs++; if (t.kerb[i] and 2 != 0) kerbSegs++ }
        val sub = KERB_SUB
        val laneQuads = t.pitLane?.let { it.x.size - 1 } ?: 0
        val total = n + kerbSegs * sub + 2 * (n / DROP_STEP + 2) + laneQuads + 5 * t.pitBoxes.size
        mx = FloatArray(n) { (t.lx[it] + t.rx[it]) * 0.5f }
        mz = FloatArray(n) { (t.lz[it] + t.rz[it]) * 0.5f }
        my = FloatArray(n) { t.y[it] }
        corners = FloatArray(total * 12)
        kind = IntArray(total)
        sample = IntArray(total)
        heightFrac = FloatArray(total)
        var c = 0
        fun put(o: Int, x: Float, z: Float, y: Float) { corners[o] = x; corners[o + 1] = z; corners[o + 2] = y }
        val my = max(t.maxY, 0.001f)
        for (i in 0 until n) {
            val j = (i + 1) % n
            val o = c * 12
            put(o, t.lx[i], t.lz[i], t.y[i]); put(o + 3, t.rx[i], t.rz[i], t.y[i])
            put(o + 6, t.rx[j], t.rz[j], t.y[j]); put(o + 9, t.lx[j], t.lz[j], t.y[j])
            kind[c] = 0; sample[c] = i; heightFrac[c] = ((t.y[i] + t.y[j]) * 0.5f / my).coerceIn(0f, 1f)
            c++
        }
        // Yuksekte duran kisimlarda: kenardan zemine ince dikey lazerler (ucunda top cizilir)
        for (side in 0..1) {
            var i = 0
            while (i < n) {
                val xi = if (side == 0) t.lx[i] else t.rx[i]; val zi = if (side == 0) t.lz[i] else t.rz[i]
                if (t.y[i] > MIN_DROP_Y && c + 1 <= total) {
                    var o = c * 12
                    put(o, xi, zi, t.y[i]); put(o + 3, xi, zi, 0f)
                    put(o + 6, xi, zi, 0f); put(o + 9, xi, zi, t.y[i])
                    kind[c] = 3; sample[c] = i; heightFrac[c] = 0f
                    c++
                }
                i += DROP_STEP
            }
        }
        // Pit seridi: orta cizgi boyunca sabit genislikte serit (kose normalleri ortalanir)
        t.pitLane?.let { pl ->
            val m = pl.x.size
            val nx = FloatArray(m); val nz = FloatArray(m)
            for (i in 0 until m) {
                val a = max(i - 1, 0); val b = min(i + 1, m - 1)
                var dx = pl.x[b] - pl.x[a]; var dz = pl.z[b] - pl.z[a]
                val l = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
                dx /= l; dz /= l
                nx[i] = -dz * pl.w * 0.5f; nz[i] = dx * pl.w * 0.5f
            }
            for (i in 0 until m - 1) {
                val o = c * 12
                put(o, pl.x[i] + nx[i], pl.z[i] + nz[i], pl.y); put(o + 3, pl.x[i] - nx[i], pl.z[i] - nz[i], pl.y)
                put(o + 6, pl.x[i + 1] - nx[i + 1], pl.z[i + 1] - nz[i + 1], pl.y); put(o + 9, pl.x[i + 1] + nx[i + 1], pl.z[i + 1] + nz[i + 1], pl.y)
                kind[c] = 4; sample[c] = n - 1; heightFrac[c] = 0f
                c++
            }
        }
        // Pit binalari: duz kutu (4 yan yuz + cati), detay yok
        for (b in t.pitBoxes) {
            val a = Math.toRadians(b.angDeg.toDouble()); val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val hx = b.w / 2f; val hz = b.d / 2f
            val cxs = floatArrayOf(-hx, hx, hx, -hx); val czs = floatArrayOf(-hz, -hz, hz, hz)
            val px = FloatArray(4) { b.x + cxs[it] * ca - czs[it] * sa }
            val pz = FloatArray(4) { b.z + cxs[it] * sa + czs[it] * ca }
            val y0 = b.y; val y1 = b.y + b.h
            for (f in 0 until 4) {
                val g = (f + 1) % 4
                val o = c * 12
                put(o, px[f], pz[f], y0); put(o + 3, px[g], pz[g], y0)
                put(o + 6, px[g], pz[g], y1); put(o + 9, px[f], pz[f], y1)
                kind[c] = if (f % 2 == 0) 5 else 6; sample[c] = n - 1; heightFrac[c] = 0f
                c++
            }
            val o = c * 12
            for (k in 0 until 4) put(o + k * 3, px[k], pz[k], y1)
            kind[c] = 7; sample[c] = n - 1; heightFrac[c] = 0f
            c++
        }
        var stripe = 0
        for (side in 0..1) {
            val flag = if (side == 0) 1 else 2
            for (i in 0 until n) {
                if (t.kerb[i] and flag == 0) continue
                val j = (i + 1) % n
                // kenar noktalari ve disa bakan yon (sol: L-R, sag: R-L)
                val ex0 = if (side == 0) t.lx[i] else t.rx[i]; val ez0 = if (side == 0) t.lz[i] else t.rz[i]
                val ex1 = if (side == 0) t.lx[j] else t.rx[j]; val ez1 = if (side == 0) t.lz[j] else t.rz[j]
                val (ox0, oz0) = outward(t, i, side)
                val (ox1, oz1) = outward(t, j, side)
                for (s in 0 until sub) {
                    val a = s / sub.toFloat(); val b = (s + 1) / sub.toFloat()
                    val o = c * 12
                    val ya = t.y[i] + (t.y[j] - t.y[i]) * a + KERB_LIFT
                    val yb = t.y[i] + (t.y[j] - t.y[i]) * b + KERB_LIFT
                    val xa = ex0 + (ex1 - ex0) * a; val za = ez0 + (ez1 - ez0) * a
                    val xb = ex0 + (ex1 - ex0) * b; val zb = ez0 + (ez1 - ez0) * b
                    val oxa = ox0 + (ox1 - ox0) * a; val oza = oz0 + (oz1 - oz0) * a
                    val oxb = ox0 + (ox1 - ox0) * b; val ozb = oz0 + (oz1 - oz0) * b
                    put(o, xa - oxa * KERB_IN, za - oza * KERB_IN, ya)
                    put(o + 3, xa + oxa * KERB_OUT, za + oza * KERB_OUT, ya)
                    put(o + 6, xb + oxb * KERB_OUT, zb + ozb * KERB_OUT, yb)
                    put(o + 9, xb - oxb * KERB_IN, zb - ozb * KERB_IN, yb)
                    kind[c] = if (stripe % 2 == 0) 1 else 2
                    sample[c] = i
                    heightFrac[c] = 0f
                    stripe++
                    c++
                }
            }
        }
        count = c
    }

    private fun outward(t: Track3D, i: Int, side: Int): Pair<Float, Float> {
        var dx = if (side == 0) t.lx[i] - t.rx[i] else t.rx[i] - t.lx[i]
        var dz = if (side == 0) t.lz[i] - t.rz[i] else t.rz[i] - t.lz[i]
        val l = sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        dx /= l; dz /= l
        return dx to dz
    }

    private companion object {
        const val KERB_SUB = 3
        const val DROP_STEP = 4
        const val MIN_DROP_Y = 0.8f
        const val KERB_LIFT = 0.15f
        const val KERB_IN = 0.4f
        const val KERB_OUT = 1.5f
    }
}
