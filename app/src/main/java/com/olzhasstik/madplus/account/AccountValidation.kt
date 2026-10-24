package com.olzhasstik.madplus.account

import java.util.Locale

object AccountValidation {
    private val iso31661 = Regex("^[A-Z]{2}$")

    fun validate(request: CreateAccountRequest) {
        require(request.name.trim().length in 1..80) { "Name must contain 1-80 characters" }
        require(request.ingameName.trim().length in 1..32) {
            "In-game name must contain 1-32 characters"
        }
        val nationality = request.nationality.trim().uppercase(Locale.US)
        require(iso31661.matches(nationality)) {
            "Nationality must be an ISO 3166-1 alpha-2 code"
        }
        DriverNumberSystem.validate(request.number)
    }
}
