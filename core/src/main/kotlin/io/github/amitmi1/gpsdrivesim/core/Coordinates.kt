package io.github.amitmi1.gpsdrivesim.core

/** Parses user-typed coordinates such as "32.0853, 34.7818" or "32.0853 34.7818". */
object Coordinates {
    private val pattern = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*°?\s*[,;\s]\s*(-?\d+(?:\.\d+)?)\s*°?\s*$""")

    /** Returns the point, or null when the text is not "latitude, longitude" in decimal degrees within range. */
    fun parse(text: String): GeoPoint? {
        val m = pattern.matchEntire(text) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }
}
