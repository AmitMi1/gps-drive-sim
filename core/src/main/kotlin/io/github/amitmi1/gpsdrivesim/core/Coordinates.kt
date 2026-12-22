package io.github.amitmi1.gpsdrivesim.core

/** Parses user-typed coordinates such as "32.0853, 34.7818" or "32.0853 34.7818". */
object Coordinates {
    private const val INVISIBLE = "\u200e\u200f\u200b\u200c\u200d\u2066\u2067\u2068\u2069\u202a\u202b\u202c\u202d\u202e\ufeff"
    private val pattern = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*°?\s*[,;\s]\s*(-?\d+(?:\.\d+)?)\s*°?\s*$""")

    /** Returns the point, or null when the text is not "latitude, longitude" in decimal degrees within range. */
    fun parse(text: String): GeoPoint? {
        // Text copied from a Hebrew or Arabic page often carries invisible direction marks, and a
        // non-breaking space instead of a space.
        val cleaned = text.filterNot { it in INVISIBLE }.map { if (it.isWhitespace() || it == '\u00a0' || it == '\u202f') ' ' else it }.joinToString("")
        val m = pattern.matchEntire(cleaned) ?: return null
        val lat = m.groupValues[1].toDoubleOrNull() ?: return null
        val lon = m.groupValues[2].toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return GeoPoint(lat, lon)
    }
}
