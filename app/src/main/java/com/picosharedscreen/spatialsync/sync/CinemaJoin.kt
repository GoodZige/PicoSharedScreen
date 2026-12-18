package com.picosharedscreen.spatialsync.sync

enum class ViewerConnection { BROWSING, CONNECTING, ONLINE, RECONNECTING }

/** The same device may be reported over both mDNS and UDP. Only use live HTTP results. */
fun activeScreenings(self: String, confirmed: List<DiscoveredCinemaRoom>) =
    confirmed.filter { it.open && it.roomId != self }.distinctBy { it.roomId }

fun autoWatch(
    screenings: List<DiscoveredCinemaRoom>,
    spatialMatches: Set<String>,
    dismissed: Set<String>
): DiscoveredCinemaRoom? {
    val choice = screenings.singleOrNull() ?: screenings.singleOrNull { it.roomId in spatialMatches }
    return choice?.takeUnless { it.screeningKey in dismissed }
}
