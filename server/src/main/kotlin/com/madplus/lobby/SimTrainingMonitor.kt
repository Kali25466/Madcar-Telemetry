package com.madplus.lobby

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.security.MessageDigest

/**
 * Sim egitimlerinin (chamy-driver PPO) ilerlemesini bellekte tutar ve /sim-training sayfasina sunar.
 * Birden fazla kosu ayni anda izlenebilir (A/B): her `run` adi ayri bir kosudur.
 * Kalici degildir (deploy/restart'ta sifirlanir). Yazma ve okuma tek anahtarla korunur:
 * MADPLUS_SIM_MONITOR_KEY (en az 16 karakter). Tanimli degilse ozellik kapalidir.
 */
class SimTrainingMonitor(private val key: String?) {
    private class RunState(val name: String) {
        val points = ArrayDeque<JsonObject>()
        val evals = ArrayDeque<JsonObject>()
        var status: String = "idle"
        var totalSteps: Long = 0
        var updatedAt: Long = 0
        var lastSteps: Long = 0
    }

    private val lock = Any()
    private val runs = LinkedHashMap<String, RunState>()
    private var latest: String = ""

    val enabled: Boolean get() = !key.isNullOrBlank() && key.length >= MIN_KEY_LENGTH

    fun authorized(supplied: String?): Boolean {
        val expected = key?.takeIf { enabled } ?: return false
        val given = supplied?.trim().orEmpty()
        if (given.isEmpty()) return false
        return MessageDigest.isEqual(expected.toByteArray(), given.toByteArray())
    }

    /** Beklenen alanlar: run, status, steps, totalSteps, reward, epLen, fps, eval, evalStd. Digerleri yok sayilir. */
    fun accept(body: JsonObject) {
        val given = body.str("run")?.take(80).orEmpty()
        val steps = body.num("steps")?.toLong()
        synchronized(lock) {
            val name = given.ifEmpty { latest }
            val st = runs.getOrPut(name) { RunState(name) }
            latest = name
            if (runs.size > MAX_RUNS) {
                runs.values.filter { it.name != name }.minByOrNull { it.updatedAt }?.let { runs.remove(it.name) }
            }
            body.str("status")?.take(16)?.let { st.status = it }
            body.num("totalSteps")?.toLong()?.let { st.totalSteps = it.coerceIn(0, MAX_STEPS) }
            st.updatedAt = System.currentTimeMillis()
            if (steps != null && steps in 0..MAX_STEPS) {
                if (st.lastSteps > 0 && steps < st.lastSteps / 2) {
                    st.points.clear()
                    st.evals.clear()
                }
                st.lastSteps = steps
                val reward = body.num("reward")
                if (reward != null) {
                    st.points.addLast(JsonObject().apply {
                        addProperty("t", st.updatedAt)
                        addProperty("steps", steps)
                        addProperty("reward", reward)
                        body.num("epLen")?.let { addProperty("epLen", it) }
                        body.num("fps")?.let { addProperty("fps", it) }
                    })
                    while (st.points.size > MAX_POINTS) st.points.removeFirst()
                }
                val eval = body.num("eval")
                if (eval != null) {
                    st.evals.addLast(JsonObject().apply {
                        addProperty("steps", steps)
                        addProperty("reward", eval)
                        body.num("evalStd")?.let { addProperty("std", it) }
                    })
                    while (st.evals.size > MAX_EVALS) st.evals.removeFirst()
                }
            }
        }
    }

    private fun toJson(st: RunState?, now: Long): JsonObject = JsonObject().apply {
        addProperty("run", st?.name ?: "")
        addProperty("status", st?.status ?: "idle")
        addProperty("totalSteps", st?.totalSteps ?: 0L)
        addProperty("updatedAt", st?.updatedAt ?: 0L)
        addProperty("serverTime", now)
        add("points", JsonArray().also { arr -> st?.points?.forEach { arr.add(it) } })
        add("evals", JsonArray().also { arr -> st?.evals?.forEach { arr.add(it) } })
    }

    /** Eski alanlar en son guncellenen kosuyu gosterir (geri uyum); `runs` tum kosulari ada gore siralar. */
    fun snapshot(): String = synchronized(lock) {
        val now = System.currentTimeMillis()
        toJson(runs[latest], now).apply {
            add("runs", JsonArray().also { arr ->
                runs.values.sortedBy { it.name }.forEach { arr.add(toJson(it, now)) }
            })
        }.toString()
    }

    private fun JsonObject.str(name: String): String? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString?.trim()

    private fun JsonObject.num(name: String): Double? =
        get(name)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
            ?.takeIf { it.isFinite() }

    companion object {
        const val MIN_KEY_LENGTH = 16
        private const val MAX_RUNS = 6
        private const val MAX_POINTS = 600
        private const val MAX_EVALS = 200
        private const val MAX_STEPS = 100_000_000_000L

        fun fromEnvironment() = SimTrainingMonitor(
            System.getenv("MADPLUS_SIM_MONITOR_KEY")?.trim()?.takeIf { it.isNotEmpty() },
        )

        /** Sayfa anahtari URL'nin # kismindan okur (sunucu loglarina dusmez), veriyi header ile ister. */
        val PAGE_HTML: String = """<!doctype html>
<html lang="tr"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex">
<title>Sim egitimi</title>
<style>
:root{color-scheme:dark}
*{box-sizing:border-box}
body{margin:0;padding:16px;background:#0d1117;color:#e6edf3;font:15px/1.45 system-ui,sans-serif}
h1{font-size:18px;margin:0 0 10px}
h2{font-size:16px;margin:0 0 4px;display:flex;align-items:center;gap:8px;flex-wrap:wrap}
.sub{color:#8b949e;font-size:13px;margin-bottom:10px;word-break:break-word}
.run{background:#0f141b;border:1px solid #30363d;border-radius:12px;padding:12px;margin-bottom:16px}
.grid{display:grid;grid-template-columns:repeat(2,1fr);gap:10px;margin-bottom:12px}
.card{background:#161b22;border:1px solid #30363d;border-radius:10px;padding:10px 12px}
.card .k{color:#8b949e;font-size:12px}
.card .v{font-size:20px;font-weight:600}
.bar{height:8px;background:#21262d;border-radius:4px;overflow:hidden;margin-bottom:12px}
.bar i{display:block;height:100%;width:0;background:#2f81f7}
.run.b .bar i{background:#d29922}
canvas{width:100%;height:220px;background:#161b22;border:1px solid #30363d;border-radius:10px}
table{width:100%;border-collapse:collapse;margin-top:10px;font-size:13px}
td,th{padding:5px 6px;text-align:left;border-bottom:1px solid #21262d}
th{color:#8b949e;font-weight:500}
#msg{color:#f85149;margin:10px 0}
.pill{display:inline-block;padding:1px 8px;border-radius:10px;background:#21262d;font-size:12px}
.running{background:#1f6f43}.done{background:#1f4f8f}.idle{background:#444}
.tag{display:inline-block;min-width:24px;text-align:center;padding:0 8px;border-radius:6px;background:#2f81f7;color:#fff;font-weight:700}
.run.b .tag{background:#d29922;color:#1a1500}
</style></head><body>
<h1>Sim egitimi</h1>
<div id="msg"></div>
<div id="cmp"></div>
<div id="runs"></div>
<script>
var KEY=(location.hash||"").replace(/^#/,"");
function fmt(n){return n==null?"-":(Math.abs(n)>=1000?(n/1000).toFixed(1)+"k":(+n).toFixed(1));}
function el(tag,cls,txt){var e=document.createElement(tag);if(cls)e.className=cls;if(txt!=null)e.textContent=txt;return e;}
function draw(cv,pts,evs,color){
  var g=cv.getContext("2d"),w=cv.width,h=cv.height;
  g.clearRect(0,0,w,h);
  if(!pts.length)return;
  var xs=pts.map(function(p){return p.steps}),ys=pts.map(function(p){return p.reward});
  evs.forEach(function(e){ys.push(e.reward)});
  var x0=Math.min.apply(null,xs),x1=Math.max.apply(null,xs)||1,y0=Math.min.apply(null,ys),y1=Math.max.apply(null,ys);
  if(y1===y0){y1=y0+1}
  var L=50,R=10,T=10,B=24;
  function X(v){return L+(v-x0)/((x1-x0)||1)*(w-L-R)}
  function Y(v){return T+(1-(v-y0)/(y1-y0))*(h-T-B)}
  g.strokeStyle="#30363d";g.fillStyle="#8b949e";g.font="20px system-ui";g.lineWidth=1;
  for(var i=0;i<=4;i++){var v=y0+(y1-y0)*i/4,y=Y(v);g.beginPath();g.moveTo(L,y);g.lineTo(w-R,y);g.stroke();g.fillText(v.toFixed(0),4,y+6);}
  g.fillText(fmt(x0),L,h-4);g.fillText(fmt(x1),w-R-60,h-4);
  g.strokeStyle=color;g.lineWidth=3;g.beginPath();
  pts.forEach(function(p,i){var x=X(p.steps),y=Y(p.reward);if(i)g.lineTo(x,y);else g.moveTo(x,y);});
  g.stroke();
  g.fillStyle="#3fb950";
  evs.forEach(function(e){g.beginPath();g.arc(X(e.steps),Y(e.reward),6,0,7);g.fill();});
}
function label(name,i){
  var m=/^\s*([A-Za-z0-9])\s*[:·.\-\)]/.exec(name||"");
  if(m)return m[1].toUpperCase();
  return String.fromCharCode(65+i);
}
function runBox(d,i){
  var pts=d.points||[],evs=d.evals||[],last=pts[pts.length-1]||{};
  var lab=label(d.run,i);
  var box=el("div","run "+(i%2?"b":"a"));
  var h=el("h2");h.appendChild(el("span","tag",lab));
  var st=el("span","pill "+(d.status||"idle"),d.status||"-");h.appendChild(st);box.appendChild(h);
  var age=d.updatedAt?Math.round((d.serverTime-d.updatedAt)/1000):null;
  box.appendChild(el("div","sub",(d.run||"-")+(age==null?"":"  |  son veri "+age+" sn once")));
  var bar=el("div","bar"),bi=el("i");bar.appendChild(bi);box.appendChild(bar);
  var lastStep=last.steps!=null?last.steps:(evs.length?evs[evs.length-1].steps:null);
  var tot=d.totalSteps||0;
  if(tot&&lastStep!=null&&lastStep>tot)tot=Math.ceil(lastStep/1e7)*1e7;
  bi.style.width=(tot&&lastStep!=null?Math.min(100,lastStep/tot*100):0)+"%";
  var grid=el("div","grid");
  [["Adim",fmt(lastStep)+(tot?" / "+fmt(tot):"")],["Ortalama odul",fmt(last.reward)],["Bolum uzunlugu",fmt(last.epLen)],["Hiz (adim/sn)",fmt(last.fps)]].forEach(function(p){
    var c=el("div","card");c.appendChild(el("div","k",p[0]));c.appendChild(el("div","v",p[1]));grid.appendChild(c);
  });
  box.appendChild(grid);
  var cv=el("canvas");cv.width=900;cv.height=440;box.appendChild(cv);
  var tb=el("table"),th=el("thead"),tr0=el("tr");
  ["Eval adimi","Odul","Std"].forEach(function(t){tr0.appendChild(el("th",null,t));});
  th.appendChild(tr0);tb.appendChild(th);var body=el("tbody");
  evs.slice(-6).reverse().forEach(function(e){
    var tr=el("tr");[fmt(e.steps),fmt(e.reward),e.std==null?"-":fmt(e.std)].forEach(function(t){tr.appendChild(el("td",null,t));});
    body.appendChild(tr);
  });
  tb.appendChild(body);box.appendChild(tb);
  box._draw=function(){draw(cv,pts.length?pts:evs.map(function(e){return {steps:e.steps,reward:e.reward}}),evs,i%2?"#d29922":"#2f81f7");};
  return box;
}
function compare(list){
  var c=document.getElementById("cmp");c.innerHTML="";
  if(list.length<2)return;
  var tb=el("table"),th=el("thead"),tr0=el("tr");
  ["Kosu","Adim","Son eval","En iyi eval"].forEach(function(t){tr0.appendChild(el("th",null,t));});
  th.appendChild(tr0);tb.appendChild(th);var body=el("tbody");
  list.forEach(function(d,i){
    var evs=d.evals||[],last=evs[evs.length-1],best=null;
    evs.forEach(function(e){if(best==null||e.reward>best)best=e.reward;});
    var tr=el("tr");[label(d.run,i),last?fmt(last.steps):"-",last?fmt(last.reward):"-",fmt(best)].forEach(function(t){tr.appendChild(el("td",null,t));});
    body.appendChild(tr);
  });
  tb.appendChild(body);c.appendChild(tb);c.style.marginBottom="16px";
}
function render(d){
  var list=(d.runs&&d.runs.length)?d.runs:[d];
  var root=document.getElementById("runs");root.innerHTML="";
  var boxes=list.map(function(r,i){var b=runBox(r,i);root.appendChild(b);return b;});
  compare(list);
  boxes.forEach(function(b){b._draw();});
}
function poll(){
  if(!KEY){document.getElementById("msg").textContent="Adresin sonuna #anahtar ekle.";return;}
  fetch("/v1/sim-training/progress",{headers:{"X-Sim-Monitor-Key":KEY},cache:"no-store"})
   .then(function(r){if(!r.ok)throw new Error(r.status===403?"Anahtar gecersiz":"Hata "+r.status);return r.json();})
   .then(function(d){document.getElementById("msg").textContent="";render(d);})
   .catch(function(e){document.getElementById("msg").textContent=e.message;});
}
poll();setInterval(poll,10000);
</script></body></html>"""
    }
}
