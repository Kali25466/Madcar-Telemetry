package com.olzhasstik.madplus.hub.data

import androidx.compose.ui.graphics.Color






enum class LeagueCategory { PARTNER, OFFICIAL, COMMUNITY }

data class League(
    val id: String,
    val name: String,
    val subtitle: String,          
    val initial: String,           
    val accentColor: Color,
    val driverCount: String,
    val nextRaceLabel: String,     
    val category: LeagueCategory,
    val featured: Boolean,
    val badge: String?,            
    val teamCount: String,
    val raceCount: String,
    val seasonCount: String,
    val nextRaceTrack: String,
    val nextRaceType: String,      
    val nextRaceCountdown: String, 
    val nextRaceDateTime: String,  
    val about: String,
)

val mockLeagues: List<League> = listOf(
    League(
        id = "apex-league", name = "Apex League", subtitle = "GT3 · Multi Class",
        initial = "A", accentColor = Color(0xFF8B5CF6),
        driverCount = "1.2K", nextRaceLabel = "Today 20:00",
        category = LeagueCategory.PARTNER, featured = true, badge = "Partner League",
        teamCount = "24", raceCount = "14", seasonCount = "3",
        nextRaceTrack = "Monza", nextRaceType = "GT3 Sprint",
        nextRaceCountdown = "In 2h 18m", nextRaceDateTime = "Today · 20:00",
        about = "Apex League is a global sim racing league focused on clean racing and " +
                "competitive multi-class GT3 action, with a full points system and steward-reviewed incidents.",
    ),
    League(
        id = "turkish-racing-league", name = "Turkish Racing League", subtitle = "Formula · 91 Cars",
        initial = "T", accentColor = Color(0xFFEF4444),
        driverCount = "868", nextRaceLabel = "Tomorrow 18:30",
        category = LeagueCategory.OFFICIAL, featured = true, badge = "Official League",
        teamCount = "18", raceCount = "10", seasonCount = "2",
        nextRaceTrack = "Silverstone", nextRaceType = "Formula Sprint",
        nextRaceCountdown = "In 22h 45m", nextRaceDateTime = "Tomorrow · 18:30",
        about = "Turkish Racing League brings classic 1991-spec formula cars to a dedicated " +
                "national community, running a full sprint calendar across historic and modern circuits.",
    ),
    League(
        id = "night-cup-series", name = "Night Cup Series", subtitle = "GT3 · Sprint",
        initial = "N", accentColor = Color(0xFF6B6B75),
        driverCount = "423", nextRaceLabel = "24 May 21:00",
        category = LeagueCategory.COMMUNITY, featured = true, badge = null,
        teamCount = "9", raceCount = "6", seasonCount = "1",
        nextRaceTrack = "Suzuka", nextRaceType = "GT3 Sprint",
        nextRaceCountdown = "In 3d 4h", nextRaceDateTime = "24 May · 21:00",
        about = "A community-run sprint cup for late-night racers -- short, sharp GT3 races " +
                "with a relaxed but clean-racing focused crowd.",
    ),
)

fun findLeague(id: String): League? = mockLeagues.find { it.id == id }
