package com.madplus.lobby

data class LobbyServerConfig(
    val host: String,
    val port: Int,
    val tokenSecret: String,
    val requireDistributed: Boolean,
    
    val stewardKey: String? = null,
) {
    init {
        require(tokenSecret.length >= 32) { "MADPLUS_TOKEN_SECRET must be at least 32 characters" }
        require(stewardKey == null || stewardKey.length >= 8) {
            "MADPLUS_STEWARD_KEY must be at least 8 characters"
        }
        if (requireDistributed) {
            require(!System.getenv("DATABASE_URL").isNullOrBlank()) {
                "DATABASE_URL is required when MADPLUS_REQUIRE_DISTRIBUTED=true"
            }
            require(!System.getenv("REDIS_URL").isNullOrBlank()) {
                "REDIS_URL is required when MADPLUS_REQUIRE_DISTRIBUTED=true"
            }
        }
    }

    companion object {
        fun fromEnvironment(): LobbyServerConfig = LobbyServerConfig(
            host = System.getenv("MADPLUS_HOST") ?: "0.0.0.0",
            port = (System.getenv("PORT") ?: System.getenv("MADPLUS_PORT") ?: "8080").toIntOrNull()
                ?: error("PORT or MADPLUS_PORT must be numeric"),
            tokenSecret = System.getenv("MADPLUS_TOKEN_SECRET")
                ?: error("MADPLUS_TOKEN_SECRET is required"),
            requireDistributed = System.getenv("MADPLUS_REQUIRE_DISTRIBUTED")
                ?.equals("true", ignoreCase = true) == true,
            stewardKey = System.getenv("MADPLUS_STEWARD_KEY")?.trim()?.takeIf { it.isNotEmpty() },
        )
    }
}
