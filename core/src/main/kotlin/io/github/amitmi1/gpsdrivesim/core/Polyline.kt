package io.github.amitmi1.gpsdrivesim.core

/**
 * Decoder for Google's encoded polyline format, as returned by OSRM with
 * `geometries=polyline` (precision 5) or `geometries=polyline6` (precision 6).
 */
object Polyline {
    fun decode(encoded: String, precision: Int = 6): List<GeoPoint> {
        require(precision in 1..10)
        val factor = Math.pow(10.0, precision.toDouble())
        val points = ArrayList<GeoPoint>(encoded.length / 4)
        var index = 0
        var lat = 0L
        var lon = 0L
        while (index < encoded.length) {
            val dLat = readValue(encoded, index).also { index = it.second }.first
            val dLon = readValue(encoded, index).also { index = it.second }.first
            lat += dLat
            lon += dLon
            points.add(GeoPoint(lat / factor, lon / factor))
        }
        return points
    }

    /** Reads one zig-zag varint starting at [start]; returns the value and the next index. */
    private fun readValue(s: String, start: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var i = start
        while (true) {
            if (i >= s.length) throw IllegalArgumentException("Truncated polyline at index $i")
            val b = s[i++].code - 63
            if (b < 0 || b > 63) throw IllegalArgumentException("Invalid polyline character at index ${i - 1}")
            result = result or ((b and 0x1f).toLong() shl shift)
            shift += 5
            if (b < 0x20) break
            if (shift > 60) throw IllegalArgumentException("Polyline value too long at index $start")
        }
        val value = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
        return value to i
    }
}
