package com.olzhasstik.madplus.hub.data










data class Track(
    val id: String,
    val name: String,
    val country: String,
    val flagEmoji: String,
    val outlineVariant: Int, 
    val isPlaceholder: Boolean = false,
)

val madcarTracks: List<Track> = listOf(
    Track("istanbul-park", "Istanbul Park", "Turkey", "🇹🇷", 0),
    Track("monza", "Monza", "Italy", "🇮🇹", 1),
    Track("spa", "Spa-Francorchamps", "Belgium", "🇧🇪", 2),
    Track("suzuka", "Suzuka", "Japan", "🇯🇵", 1),
    Track("red-bull-ring", "Red Bull Ring", "Austria", "🇦🇹", 0),
    Track("castellet", "Castellet", "France", "🇫🇷", 2),
    Track("nurburgring", "Nürburgring", "Germany", "🇩🇪", 1),
    Track("nuremberg", "Nuremberg", "Germany", "🇩🇪", 0),
    Track("nuremberg-reverse", "Nuremberg Reverse", "Germany", "🇩🇪", 0, isPlaceholder = true),
    Track("portimao", "Portimão", "Portugal", "🇵🇹", 0),
    Track("sarthe", "Sarthe (No Chicanes)", "France", "🇫🇷", 1),
    Track("daytona", "Daytona", "United States", "🇺🇸", 2),
    Track("imola", "Imola", "Italy", "🇮🇹", 0),
    Track("sebring", "Sebring", "United States", "🇺🇸", 1),
    Track("road-atlanta", "Atlanta", "United States", "🇺🇸", 2),
    Track("laguna-seca", "Laguna Seca", "United States", "🇺🇸", 0),
    Track("plymouth", "Plymouth", "United States", "🇺🇸", 1),
    Track("bathurst", "Bathurst", "Australia", "🇦🇺", 2),
    Track("oval", "Oval", "United States", "🇺🇸", 0),
    Track("silverstone", "Silverstone", "United Kingdom", "🇬🇧", 1),
    Track("interlagos", "Interlagos", "Brazil", "🇧🇷", 2),
    Track("florence", "Florence", "Italy", "🇮🇹", 0),
    Track("kingsdown", "Kingsdown", "United Kingdom", "🇬🇧", 1),
    Track("barcelona", "Barcelona", "Spain", "🇪🇸", 2),
    Track("budapest", "Budapest", "Hungary", "🇭🇺", 0),
    Track("shanghai", "Shanghai", "China", "🇨🇳", 1),
    Track("mexico", "Mexico", "Mexico", "🇲🇽", 2),
    Track("melbourne", "Melbourne", "Australia", "🇦🇺", 0),
    Track("hockenheim", "Hockenheim", "Germany", "🇩🇪", 1),
    Track("zandvoort", "Zandvoort", "Netherlands", "🇳🇱", 2),
    Track("montreal", "Montreal", "Canada", "🇨🇦", 0),
    Track("qatar", "Qatar", "Qatar", "🇶🇦", 1),
)

fun findTrack(id: String): Track? = madcarTracks.find { it.id == id }
