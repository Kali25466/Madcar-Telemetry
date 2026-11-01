package com.madplus.lobby

import io.ktor.serialization.gson.gson
import io.ktor.server.application.*
import io.ktor.server.plugins.callloging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.request.contentType
import io.ktor.server.request.header
import io.ktor.server.routing.post
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.response.respondBytes
import io.ktor.server.response.header
import io.ktor.server.response.respondRedirect
import io.ktor.http.encodeURLParameter
import io.ktor.server.routing.get
import io.ktor.server.routing.delete
import io.ktor.server.routing.routing
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import java.time.Duration

fun main() {
    val config = LobbyServerConfig.fromEnvironment()
    val tokens = HmacTokenVerifier(config.tokenSecret)
    val auth = AuthService(issuer = tokens, stewardKey = config.stewardKey)
    
    
    
    
    val discord = DiscordConfig.fromEnvironment()?.let {
        DiscordAuthService(it, tokens, ttlMs = DISCORD_SESSION_TTL_MS)
    }
    
    val guildRoles = GuildRoleResolver.fromEnvironment()
    
    
    val roster = RoomRosterService()
    
    val leagues = LeagueDirectory.fromEnvironment()
    // Yaris raporlari Mongo'da kalici (MONGO_URI yoksa eski bellek-ici davranis).
    leagues.reportStore = RaceReportStore.fromEnvironment()
    // Chamy egitim verisi. MADPLUS_TRAINING_ENABLED=true olmadikca yeni veri kabul etmez.
    val training = TrainingStore.fromEnvironment()
    // Pist bazinda en iyi turlar (Tracks > class siralamasi).
    val laps = LapStore.fromEnvironment()
    val lapTraces = LapTraceStore.fromEnvironment()
    val sessionLaps = SessionLapStore.fromEnvironment()
    val peerFlags = PeerFlagStore.fromEnvironment()
    val cutScanRunning = java.util.concurrent.atomic.AtomicBoolean(false)
    val cutScanStatus = java.util.concurrent.atomic.AtomicReference("""{"state":"never"}""")
    val accountData = AccountDataStore.fromEnvironment()
    // Destekci anahtarlari (Gumroad lisans anahtari ile reklamsiz/rozet).
    val supporters = SupporterStore.fromEnvironment()
    // Topluluk HUD marketplace'i (eser koduyla paylasim).
    val huds = HudStore.fromEnvironment()
    // Katalogda olmayan araclar icin kullanici ekran goruntuleri (Chamy yetkili kanala iletir).
    val carSubmissions = CarSubmissionStore.fromEnvironment()
    // Canli yaris izleme (bellek-ici, sureli).
    val live = LiveBroadcastService()
    val service = LobbyService(
        tokenVerifier = tokens,
        clock = { System.currentTimeMillis() },
        store = LobbyStoreFactory.fromEnvironment(),
        eventBus = eventBusFromEnvironment(),
    )

    io.ktor.server.engine.embeddedServer(
        io.ktor.server.netty.Netty,
        host = config.host,
        port = config.port,
    ) {
        install(CallLogging)
        install(ContentNegotiation) { gson() }
        install(StatusPages) {
            exception<IllegalArgumentException> { call, cause ->
                call.respond(io.ktor.http.HttpStatusCode.BadRequest, ErrorResponse(cause.message ?: "Invalid request"))
            }
            exception<SecurityException> { call, cause ->
                call.respond(io.ktor.http.HttpStatusCode.Unauthorized, ErrorResponse(cause.message ?: "Unauthorized"))
            }
            exception<IllegalStateException> { call, cause ->
                call.respond(io.ktor.http.HttpStatusCode.Conflict, ErrorResponse(cause.message ?: "Conflict"))
            }
        }
        install(WebSockets) {
            pingPeriod = Duration.ofSeconds(15)
            timeout = Duration.ofSeconds(30)
            maxFrameSize = 64L * 1024L
        }
        val simMonitor = SimTrainingMonitor.fromEnvironment()
        routing {
            get("/health") { call.respond(HealthResponse("ok")) }
            // Sim egitimi izleme: sayfa herkese acik ama bos; veri anahtarla (MADPLUS_SIM_MONITOR_KEY).
            get("/sim-training") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                call.respondText(SimTrainingMonitor.PAGE_HTML, io.ktor.http.ContentType.Text.Html)
            }
            get("/v1/sim-training/progress") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                if (!simMonitor.enabled) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Sim training monitor is not enabled"),
                    )
                }
                if (!simMonitor.authorized(call.request.header("X-Sim-Monitor-Key"))) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Monitor key is invalid"),
                    )
                }
                call.respondText(simMonitor.snapshot(), io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/sim-training/progress") {
                if (!simMonitor.enabled) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Sim training monitor is not enabled"),
                    )
                }
                if (!simMonitor.authorized(call.request.header("X-Sim-Monitor-Key"))) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Monitor key is invalid"),
                    )
                }
                val raw = call.receiveText()
                require(raw.length <= 8192) { "Body too large" }
                val obj = runCatching { com.google.gson.JsonParser.parseString(raw).asJsonObject }.getOrNull()
                    ?: throw IllegalArgumentException("Invalid JSON")
                simMonitor.accept(obj)
                call.respondText("{\"ok\":true}", io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/auth/token") {
                val request = call.receive<TokenRequest>()
                call.respond(auth.issueToken(request, call.request.header("X-MadPlus-Steward-Key")))
            }
            post("/v1/auth/discord") {
                val service = discord ?: return@post call.respond(
                    io.ktor.http.HttpStatusCode.ServiceUnavailable,
                    ErrorResponse("Discord sign-in is not configured on this server"),
                )
                
                
                
                val raw = call.receiveText()
                val request = runCatching {
                    com.google.gson.Gson().fromJson(raw, DiscordLoginRequest::class.java)
                }.getOrNull()
                if (request?.code.isNullOrBlank()) {
                    System.err.println(
                        "discord login rejected: content-type=${call.request.contentType()} " +
                            "len=${raw.length} body=${raw.take(600)}"
                    )
                    throw IllegalArgumentException("Authorization code is required")
                }
                call.respond(service.login(request!!))
            }
            






            get("/v1/auth/discord/callback") {
                val query = call.request.queryParameters
                val target = buildString {
                    append("madplus://auth")
                    val parts = listOfNotNull(
                        query["code"]?.let { "code=${it.encodeURLParameter()}" },
                        query["state"]?.let { "state=${it.encodeURLParameter()}" },
                        query["error"]?.let { "error=${it.encodeURLParameter()}" },
                        query["error_description"]?.let {
                            "error_description=${it.encodeURLParameter()}"
                        },
                    )
                    if (parts.isNotEmpty()) append("?").append(parts.joinToString("&"))
                }
                call.respondRedirect(target, permanent = false)
            }
            get("/v1/guilds/{guildId}/role") {
                val resolver = guildRoles ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.ServiceUnavailable,
                    ErrorResponse("Role lookup is not configured on this server"),
                )
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                if (discordId == principal.accountId) {
                    throw SecurityException("Role lookup requires a Discord-linked account")
                }
                val guildId = call.parameters["guildId"]
                    ?: throw IllegalArgumentException("Guild id is required")
                call.respond(resolver.resolve(guildId, discordId))
            }

            post("/v1/me/sync") {
                val principal = service.authenticate(call.request.header("Authorization"))
                if (!principal.accountId.startsWith("discord:")) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Account sync requires a Discord-linked account"),
                    )
                }
                if (!accountData.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Account recovery storage is not configured"),
                    )
                }
                val merged = accountData.sync(
                    principal.accountId,
                    call.receiveText(),
                    sessionLaps.personalBests(principal.accountId),
                )
                call.respondText(merged, io.ktor.http.ContentType.Application.Json)
            }
            




            get("/v1/me/supporter") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val supporter = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    supporters.available && supporters.isSupporter(principal.accountId)
                }
                call.response.header("Cache-Control", "no-store")
                call.respond(SupporterStatusResponse(supporter))
            }
            post("/v1/me/supporter/redeem") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val request = call.receive<SupporterRedeemRequest>()
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    supporters.redeem(principal.accountId, request.licenseKey.orEmpty())
                }
                when (result) {
                    SupporterStore.Redeem.Ok -> call.respond(SupporterStatusResponse(true))
                    is SupporterStore.Redeem.Rejected -> call.respond(
                        io.ktor.http.HttpStatusCode.UnprocessableEntity,
                        ErrorResponse(result.reason),
                    )
                    is SupporterStore.Redeem.Unavailable -> call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse(result.reason),
                    )
                }
            }

            post("/v1/rooms/roster") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val submission = call.receive<RoomRosterService.RosterSubmission>()
                call.respond(roster.submit(principal.accountId, submission))
            }
            get("/v1/rooms/{roomCode}/roster") {
                service.authenticate(call.request.header("Authorization"))
                call.respond(roster.fetch(call.parameters["roomCode"]))
            }
            delete("/v1/rooms/{roomCode}/roster") {
                service.authenticate(call.request.header("Authorization"))
                roster.reset(call.parameters["roomCode"])
                call.respond(HealthResponse("ok"))
            }
            



            post("/v1/leagues/sync") {
                if (!leagues.configured) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("League sync is not configured on this server"),
                    )
                }
                val count = leagues.sync(call.request.header("X-MadPlus-League-Key"), call.receiveText())
                call.respond(LeagueSyncResponse(count))
            }
            post("/v1/races/report") {
                
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                if (discordId == principal.accountId) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Sign in with Discord to report races"),
                    )
                }
                val raw = call.receiveText()
                val seq = leagues.addRaceReport(discordId, raw)
                // En iyi turlari kalici kaydet (Tracks > class siralamasi).
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { laps.record(com.google.gson.JsonParser.parseString(raw).asJsonObject) }
                }
                call.respond(LeagueSyncResponse(seq.toInt()))
            }
            get("/v1/races/reports") {
                
                val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                val boot = call.request.queryParameters["boot"]
                call.respondText(
                    leagues.raceReportsSince(call.request.header("X-MadPlus-League-Key"), since, boot),
                    io.ktor.http.ContentType.Application.Json,
                )
            }
            post("/v1/cars/submissions") {
                if (!carSubmissions.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Screenshot storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                if (!principal.accountId.startsWith("discord:")) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Sign in with Discord to send a car screenshot"),
                    )
                }
                val raw = call.receiveText()
                val seq = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    carSubmissions.submit(principal.accountId, raw)
                }
                call.respond(LeagueSyncResponse(seq.toInt()))
            }
            get("/v1/cars/submissions") {
                leagues.verifyKey(call.request.header("X-MadPlus-League-Key"))
                val since = call.request.queryParameters["since"]?.toLongOrNull() ?: 0L
                val (list, last) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    carSubmissions.since(since, 3)
                }
                val body = com.google.gson.JsonObject().apply {
                    addProperty("lastSeq", last)
                    add("submissions", list)
                }
                call.respondText(body.toString(), io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/ratings/sync") {
                val count = leagues.syncRatings(call.request.header("X-MadPlus-League-Key"), call.receiveText())
                call.respond(LeagueSyncResponse(count))
            }
            get("/v1/ratings/me") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                val rating = leagues.ratingFor(discordId)
                    ?: return@get call.respond(
                        io.ktor.http.HttpStatusCode.NotFound,
                        ErrorResponse("No rated races yet"),
                    )
                call.respondText(rating.toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/me/sessions") {
                
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                if (discordId == principal.accountId) {
                    return@get call.respondText("{\"sessions\":[]}", io.ktor.http.ContentType.Application.Json)
                }
                call.respondText(leagues.sessionsFor(discordId).toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/ratings/top") {
                call.respondText(leagues.ratingTop(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/ratings/driver/{discordId}") {
                service.authenticate(call.request.header("Authorization"))
                val id = call.parameters["discordId"].orEmpty()
                require(id.matches(Regex("\\d{15,21}"))) { "Invalid driver id" }
                val profile = leagues.driverProfile(id)
                    ?: return@get call.respond(
                        io.ktor.http.HttpStatusCode.NotFound,
                        ErrorResponse("Driver not found"),
                    )
                call.respondText(profile.toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/ratings/race") {
                service.authenticate(call.request.header("Authorization"))
                val id = call.request.queryParameters["id"].orEmpty()
                require(id.isNotBlank() && id.length <= 120) { "Invalid race id" }
                val race = leagues.raceDetail(id)
                    ?: return@get call.respond(
                        io.ktor.http.HttpStatusCode.NotFound,
                        ErrorResponse("Race details are not available"),
                    )
                call.respondText(race.toString(), io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/presence") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                if (discordId == principal.accountId) {
                    return@post call.respond(io.ktor.http.HttpStatusCode.Forbidden, ErrorResponse("Sign in with Discord"))
                }
                val raw = call.receiveText()
                require(raw.length <= 2_000) { "Presence payload too large" }
                val body = com.google.gson.JsonParser.parseString(raw).asJsonObject
                fun str(key: String) = body.get(key)?.takeIf { it.isJsonPrimitive }?.asString
                leagues.beat(discordId, str("state"), str("avatarUrl"))
                call.respond(HealthResponse("ok"))
            }
            post("/v1/training/chunks") {
                if (!training.collecting) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Training data collection is disabled"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val discordId = principal.accountId.removePrefix("discord:")
                if (discordId == principal.accountId) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Sign in with Discord to contribute"),
                    )
                }
                val raw = call.receiveText()
                require(raw.length <= TrainingStore.MAX_BODY_CHARS) { "Training chunk is too large" }
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    training.submit(discordId, raw)
                }
                if (result == TrainingSubmitResult.QUOTA_EXCEEDED) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.TooManyRequests,
                        ErrorResponse("Daily contribution limit reached"),
                    )
                }
                call.respond(TrainingSubmitResponse(result.name.lowercase()))
            }
            get("/v1/training/chunks") {
                // Kaggle/egitim icin disa aktarma. X-MadPlus-Training-Key zorunlu.
                val after = call.request.queryParameters["after"]
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 200).coerceIn(1, 1000)
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    training.export(call.request.header("X-MadPlus-Training-Key"), after, limit)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/training/stats") {
                // Yalniz sayilar (parca, ornek, katilimci, pist kirilimi). X-MadPlus-Training-Key zorunlu.
                call.response.header("Cache-Control", "no-store, max-age=0")
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    training.stats(call.request.header("X-MadPlus-Training-Key"))
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/training/optout") {
                // "Verimi Chamy icin kullanmayin" talebi: kisiyi listeye ekler, mevcut verisini siler.
                val request = call.receive<TrainingOptOutRequest>()
                val deleted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    training.optOut(call.request.header("X-MadPlus-Training-Key"), request.discordId)
                }
                call.respond(LeagueSyncResponse(deleted))
            }
            post("/v1/records/sync") {
                if (!leagues.configured) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("League sync is not configured on this server"),
                    )
                }
                val count = leagues.syncRecords(call.request.header("X-MadPlus-League-Key"), call.receiveText())
                call.respond(LeagueSyncResponse(count))
            }
            post("/v1/huds") {
                val principal = service.authenticate(call.request.header("Authorization"))
                if (!huds.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("HUD marketplace is not configured on this server"),
                    )
                }
                val declared = call.request.header("Content-Length")?.toLongOrNull() ?: 0L
                require(declared <= HudStore.MAX_BODY_CHARS) { "HUD is too large" }
                val body = call.receiveText()
                val code = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    huds.publish(principal.accountId, body)
                }
                call.respondText(
                    "{\"code\":\"$code\"}",
                    io.ktor.http.ContentType.Application.Json,
                )
            }
            get("/v1/huds") {
                service.authenticate(call.request.header("Authorization"))
                val sort = call.request.queryParameters["sort"]?.takeIf { it == "popular" } ?: "new"
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 30).coerceIn(1, 50)
                val skip = (call.request.queryParameters["skip"]?.toIntOrNull() ?: 0).coerceIn(0, 5000)
                val query = call.request.queryParameters["q"]
                val category = call.request.queryParameters["category"]
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    huds.list(sort, limit, skip, query, category)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/huds/mine") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    huds.listMine(principal.accountId)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/huds/{code}") {
                service.authenticate(call.request.header("Authorization"))
                val code = call.parameters["code"].orEmpty()
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    // ?preview=1 is used by the detail page; it must not inflate the download count.
                    huds.fetchByCode(code, countDownload = call.request.queryParameters["preview"] != "1")
                } ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.NotFound,
                    ErrorResponse("No HUD found for that code"),
                )
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            delete("/v1/huds/{code}") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val code = call.parameters["code"].orEmpty()
                val removed = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    huds.delete(principal.accountId, code)
                }
                if (removed) {
                    call.respondText("{\"ok\":true}", io.ktor.http.ContentType.Application.Json)
                } else {
                    call.respond(io.ktor.http.HttpStatusCode.NotFound, ErrorResponse("HUD not found"))
                }
            }
            // Canli yaris izleme: bir telefon grid'i iter, kodu bilen sayfadan izler. Bellekte, kalici degil.
            post("/v1/live/start") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val raw = call.receiveText()
                require(raw.length <= 1024) { "Body too large" }
                val title = runCatching {
                    com.google.gson.JsonParser.parseString(raw).asJsonObject.get("title")?.asString
                }.getOrNull()
                call.respondText(
                    com.google.gson.Gson().toJson(live.start(principal.accountId, title)),
                    io.ktor.http.ContentType.Application.Json,
                )
            }
            post("/v1/live/{code}/push") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val key = call.request.header("X-Live-Key").orEmpty()
                val raw = call.receiveText()
                live.push(call.parameters["code"].orEmpty(), key, raw, principal.accountId)
                call.respondText("{\"ok\":true}", io.ktor.http.ContentType.Application.Json)
            }
            delete("/v1/live/{code}") {
                val principal = service.authenticate(call.request.header("Authorization"))
                live.stop(call.parameters["code"].orEmpty(), call.request.header("X-Live-Key").orEmpty(), principal.accountId)
                call.respondText("{\"ok\":true}", io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/live/{code}") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val json = live.view(call.parameters["code"].orEmpty())
                    ?: return@get call.respond(
                        io.ktor.http.HttpStatusCode.NotFound,
                        ErrorResponse("No live race for that code"),
                    )
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/live") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                call.respondText(LiveViewPage.HTML, io.ktor.http.ContentType.Text.Html)
            }
            get("/live/{code}") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                call.respondText(LiveViewPage.HTML, io.ktor.http.ContentType.Text.Html)
            }
            post("/v1/admin/lap-adjust") {
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val body = com.google.gson.JsonParser.parseString(call.receiveText()).asJsonObject
                val driver = body.get("driverName").asString.trim()
                val track = body.get("trackId").asString.trim()
                val carClass = body.get("carClass").asString.trim()
                val newMs = body.get("lapTimeMs").asLong
                require(driver.isNotEmpty() && track.isNotEmpty() && carClass.isNotEmpty()) { "Missing fields" }
                require(newMs in 10_000L..(20 * 60 * 1_000L)) { "Invalid lap time" }
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val t = if (lapTraces.available) lapTraces.adjust(driver, track, carClass, newMs) else 0
                    val s = if (sessionLaps.available) sessionLaps.adjust(driver, track, carClass, newMs) else 0
                    t to s
                }
                call.respondText(
                    """{"lapTraces":${result.first},"sessionLaps":${result.second}}""",
                    io.ktor.http.ContentType.Application.Json,
                )
            }
            post("/v1/admin/cut-scan") {
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                // Tarama dakikalar surebilir: arka planda calisir, istemci beklemez (GET ile durum okunur).
                if (!cutScanRunning.compareAndSet(false, true)) {
                    return@post call.respondText(
                        """{"state":"running"}""", io.ktor.http.ContentType.Application.Json,
                    )
                }
                cutScanStatus.set("""{"state":"running","startedAt":${System.currentTimeMillis()}}""")
                Thread {
                    try {
                        val result = lapTraces.rescanCuts()
                        cutScanStatus.set(
                            """{"state":"done","scanned":${result.first},"flagged":${result.second},"finishedAt":${System.currentTimeMillis()}}""",
                        )
                    } catch (error: Throwable) {
                        cutScanStatus.set(
                            """{"state":"failed","error":${com.google.gson.Gson().toJson(error.message ?: error.javaClass.simpleName)}}""",
                        )
                    } finally {
                        cutScanRunning.set(false)
                    }
                }.apply { isDaemon = true; name = "cut-scan" }.start()
                call.respondText("""{"state":"started"}""", io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/cut-detail") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val q = call.request.queryParameters
                val accountId = q["accountId"]?.trim().orEmpty()
                val track = q["track"]?.trim().orEmpty()
                val carClass = q["class"]?.trim().orEmpty()
                require(accountId.isNotEmpty() && track.isNotEmpty() && carClass.isNotEmpty()) {
                    "accountId, track and class are required"
                }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    lapTraces.cutDetail(accountId, track, carClass)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/cut-flags") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val arr = com.google.gson.JsonArray()
                    lapTraces.reportRows().forEach { row ->
                        val suspect = row.getBoolean("cutSuspect", false)
                        val penalty = (row.get("cutPenaltyMs") as? Number)?.toLong() ?: 0L
                        if (!suspect && penalty <= 0L) return@forEach
                        arr.add(com.google.gson.JsonObject().apply {
                            addProperty("driverName", row.getString("driverName"))
                            addProperty("trackId", row.getString("trackId"))
                            addProperty("carClass", row.getString("carClass"))
                            addProperty("lapTimeMs", (row.get("lapTimeMs") as? Number)?.toLong() ?: 0L)
                            (row.get("rawLapTimeMs") as? Number)?.let { addProperty("rawLapTimeMs", it.toLong()) }
                            addProperty("cutPenaltyMs", penalty)
                            (row.get("cutMaxDevM") as? Number)?.let { addProperty("cutMaxDevM", it.toDouble()) }
                            addProperty("cutSuspect", suspect)
                        })
                    }
                    arr
                }
                call.respondText(out.toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/cut-scan") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                call.respondText(cutScanStatus.get(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/session") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val code = SessionCode.normalize(call.request.queryParameters["code"].orEmpty())
                    ?: throw IllegalArgumentException("Invalid session code")
                // Once oda/yaris kodu: yarisin sonuclari + katilimcilar.
                leagues.raceByCode(code)?.let { race ->
                    return@get call.respondText(
                        com.google.gson.JsonObject().apply {
                            addProperty("kind", "race")
                            add("race", race)
                        }.toString(),
                        io.ktor.http.ContentType.Application.Json,
                    )
                }
                if (!lapTraces.available) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    lapTraces.bySessionCode(code)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/stats") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    leagues.presenceStats().apply {
                        addProperty("discordAccountsSynced", if (accountData.available) accountData.count() else -1L)
                    }
                }
                call.respondText(json.toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/lap-find") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val name = call.request.queryParameters["name"]?.trim().orEmpty()
                require(name.length in 2..40) { "name must be 2-40 characters" }
                val rows = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val all = com.google.gson.JsonArray()
                    if (lapTraces.available) lapTraces.findByName(name).forEach { all.add(it) }
                    if (sessionLaps.available) sessionLaps.findByName(name).forEach { all.add(it) }
                    all
                }
                call.respondText(rows.toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/cheat-report") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                if (!lapTraces.available || !sessionLaps.available) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap storage is not configured"),
                    )
                }
                val since = call.request.queryParameters["since"]?.toLongOrNull()
                    ?: (System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000)
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    CheatReport.build(lapTraces, sessionLaps, since, peerFlags)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/admin/lap-delete") {
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                val body = com.google.gson.JsonParser.parseString(call.receiveText()).asJsonObject
                val accountId = body.get("accountId")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val driver = body.get("driverName")?.takeIf { it.isJsonPrimitive }?.asString?.trim().orEmpty()
                val track = body.get("trackId").asString.trim()
                val carClass = body.get("carClass").asString.trim()
                require((driver.isNotEmpty() || accountId.isNotEmpty()) && track.isNotEmpty() && carClass.isNotEmpty()) {
                    "Missing fields"
                }
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (accountId.isNotEmpty()) {
                        val t = if (lapTraces.available) lapTraces.deleteLapByAccount(accountId, track, carClass) else 0L
                        val s = if (sessionLaps.available) sessionLaps.deleteLapByAccount(accountId, track, carClass) else 0L
                        t to s
                    } else {
                        val t = if (lapTraces.available) lapTraces.deleteLap(driver, track, carClass) else 0L
                        val s = if (sessionLaps.available) sessionLaps.deleteLap(driver, track, carClass) else 0L
                        t to s
                    }
                }
                call.respondText(
                    """{"lapTraces":${result.first},"sessionLaps":${result.second}}""",
                    io.ktor.http.ContentType.Application.Json,
                )
            }
            get("/v1/records/laps") {
                val track = call.request.queryParameters["track"]?.trim()?.take(64)
                require(!track.isNullOrEmpty()) { "track is required" }
                val limit = (call.request.queryParameters["limit"]?.toIntOrNull() ?: 300).coerceIn(1, 500)
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    laps.top(track, limit)
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/telemetry/lap-traces") {
                if (!lapTraces.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    lapTraces.submitDetailed(principal.accountId, call.receiveText())
                }
                call.respond(LapTraceSubmitResponse(result.stored, result.cutSuspect))
            }
            post("/v1/telemetry/session-laps") {
                if (!sessionLaps.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Session lap storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val raw = call.receiveText()
                require(raw.length <= 16_384) { "Session lap request is too large" }
                val updated = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    sessionLaps.submit(principal.accountId, raw)
                }
                call.respond(LapTraceSubmitResponse(updated))
            }
            post("/v1/telemetry/peer-flags") {
                if (!peerFlags.available) {
                    return@post call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Peer flag storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val raw = call.receiveText()
                require(raw.length <= 4_096) { "Peer flag request is too large" }
                val stored = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    peerFlags.submit(principal.accountId, raw)
                }
                call.respond(LapTraceSubmitResponse(stored))
            }
            get("/v1/telemetry/lap-traces/benchmarks") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                if (!lapTraces.available || !sessionLaps.available) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val carClass = call.request.queryParameters["class"]?.trim()
                require(carClass == null || carClass in setOf(
                    "F1_1975", "F1_1991", "F1_2004", "F1_2021", "GT3", "HYPERCAR", "PORSCHE",
                )) { "Invalid car class" }
                val moddedFilter = when (call.request.queryParameters["modded"]) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    mergeSessionLapSummaries(
                        sessionLaps.summaries(carClass, moddedFilter, lapTraces.flaggedCuts()),
                        lapTraces.summaries(carClass, moddedFilter),
                    )
                }
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/admin/lap-traces") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                val expected = config.stewardKey
                val supplied = call.request.header("X-MadPlus-Steward-Key")?.trim().orEmpty()
                if (expected == null || supplied.isEmpty() ||
                    !java.security.MessageDigest.isEqual(expected.toByteArray(), supplied.toByteArray())
                ) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.Forbidden,
                        ErrorResponse("Steward key is invalid"),
                    )
                }
                if (!lapTraces.available) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val track = call.request.queryParameters["track"]?.trim()?.take(64)
                val carClass = call.request.queryParameters["class"]?.trim()
                val driver = call.request.queryParameters["driver"]?.trim()?.take(64)
                require(!track.isNullOrEmpty() && !carClass.isNullOrEmpty()) { "track and class are required" }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    if (driver.isNullOrEmpty()) lapTraces.listDrivers(track, carClass)
                    else lapTraces.byDriver(driver, track, carClass)
                } ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.NotFound,
                    ErrorResponse("No lap trace for this driver, track and class"),
                )
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/telemetry/lap-traces/best") {
                call.response.header("Cache-Control", "no-store, max-age=0")
                if (!lapTraces.available) {
                    return@get call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val track = call.request.queryParameters["track"]?.trim()?.take(64)
                require(!track.isNullOrEmpty()) { "track is required" }
                val carClass = call.request.queryParameters["class"]?.trim()
                require(carClass in setOf(
                    "F1_1975", "F1_1991", "F1_2004", "F1_2021", "GT3", "HYPERCAR", "PORSCHE",
                )) { "Invalid car class" }
                val moddedFilter = when (call.request.queryParameters["modded"]) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
                val atOrSlowerThanMs = call.request.queryParameters["atOrSlowerThanMs"]
                    ?.toLongOrNull()
                    ?.also { require(it > 0L) { "atOrSlowerThanMs must be positive" } }
                    ?: call.request.queryParameters["atOrSlowerThanMs"]?.let {
                        throw IllegalArgumentException("Invalid atOrSlowerThanMs")
                    }
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    lapTraces.best(track, carClass!!, moddedFilter, atOrSlowerThanMs)
                } ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.NotFound,
                    ErrorResponse("No validated lap trace for this track and class"),
                )
                call.respondText(json, io.ktor.http.ContentType.Application.Json)
            }
            delete("/v1/telemetry/lap-traces/me") {
                if (!lapTraces.available) {
                    return@delete call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Lap trace storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val deleted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    lapTraces.delete(principal.accountId)
                }
                call.respond(LapTraceDeleteResponse(deleted))
            }
            delete("/v1/telemetry/session-laps/me") {
                if (!sessionLaps.available) {
                    return@delete call.respond(
                        io.ktor.http.HttpStatusCode.ServiceUnavailable,
                        ErrorResponse("Session lap storage is not configured"),
                    )
                }
                val principal = service.authenticate(call.request.header("Authorization"))
                val deleted = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    sessionLaps.delete(principal.accountId)
                }
                call.respond(LapTraceDeleteResponse(deleted))
            }
            get("/v1/records") {
                
                call.respondText(leagues.records(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/leagues") {
                service.authenticate(call.request.header("Authorization"))
                call.respondText(leagues.list().toString(), io.ktor.http.ContentType.Application.Json)
            }
            get("/v1/cdn") {
                
                val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    leagues.fetchCdn(call.request.queryParameters["u"])
                } ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.NotFound,
                    ErrorResponse("Image not found"),
                )
                val type = runCatching { io.ktor.http.ContentType.parse(image.second) }
                    .getOrDefault(io.ktor.http.ContentType.Image.PNG)
                call.response.header("Cache-Control", "public, max-age=21600")
                call.respondBytes(image.first, type)
            }
            get("/v1/leagues/{guildId}/image/{kind}") {
                
                val image = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    leagues.image(call.parameters["guildId"], call.parameters["kind"])
                } ?: return@get call.respond(
                    io.ktor.http.HttpStatusCode.NotFound,
                    ErrorResponse("Image not found"),
                )
                val type = runCatching { io.ktor.http.ContentType.parse(image.second) }
                    .getOrDefault(io.ktor.http.ContentType.Image.PNG)
                call.response.header("Cache-Control", "public, max-age=21600")
                call.respondBytes(image.first, type)
            }
            get("/v1/leagues/{guildId}") {
                service.authenticate(call.request.header("Authorization"))
                val league = leagues.getPublic(call.parameters["guildId"])
                    ?: return@get call.respond(
                        io.ktor.http.HttpStatusCode.NotFound,
                        ErrorResponse("League not found"),
                    )
                call.respondText(league.toString(), io.ktor.http.ContentType.Application.Json)
            }
            post("/v1/lobbies") {
                val principal = service.authenticate(call.request.header("Authorization"))
                val request = call.receive<CreateLobbyRequest>()
                call.respond(service.createLobby(principal, request))
            }
            webSocket("/v1/lobbies/{lobbyCode}/ws") {
                val code = call.parameters["lobbyCode"] ?: throw IllegalArgumentException("Lobby code is required")
                service.handle(this, code)
            }
        }
    }.start(wait = true)
}

data class HealthResponse(val status: String)
data class ErrorResponse(val error: String)
data class LapTraceSubmitResponse(val updatedBest: Boolean, val cutSuspect: Boolean = false)
data class LapTraceDeleteResponse(val deleted: Long)
data class CreateLobbyRequest(
    val ownerAccountId: String,
    val trackName: String,
    val maxDrivers: Int = 30,
)
