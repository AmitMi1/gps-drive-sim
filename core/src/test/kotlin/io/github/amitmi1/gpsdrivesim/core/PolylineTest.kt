package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.roundToLong

class PolylineTest {
    @Test
    fun decodesGoogleReferenceExample() {
        // Example from Google's encoded polyline algorithm documentation (precision 5).
        val pts = Polyline.decode("_p~iF~ps|U_ulLnnqC_mqNvxq`@", precision = 5)
        assertEquals(3, pts.size)
        assertEquals(38.5, pts[0].lat, 1e-9); assertEquals(-120.2, pts[0].lon, 1e-9)
        assertEquals(40.7, pts[1].lat, 1e-9); assertEquals(-120.95, pts[1].lon, 1e-9)
        assertEquals(43.252, pts[2].lat, 1e-9); assertEquals(-126.453, pts[2].lon, 1e-9)
    }

    @Test
    fun roundTripsPrecision6() {
        val original = listOf(GeoPoint(32.070001, 34.780002), GeoPoint(32.095123, 34.790456), GeoPoint(-33.868820, 151.209296))
        val decoded = Polyline.decode(encode(original, 6), precision = 6)
        assertEquals(original.size, decoded.size)
        original.zip(decoded).forEach { (a, b) ->
            assertEquals(a.lat, b.lat, 1e-9)
            assertEquals(a.lon, b.lon, 1e-9)
        }
    }

    @Test
    fun emptyStringIsNoPoints() {
        assertEquals(0, Polyline.decode("").size)
    }

    @Test(expected = IllegalArgumentException::class)
    fun truncatedInputIsRejected() {
        Polyline.decode("_p~iF~ps|U_ulL", precision = 5).size // last value has no longitude
        Polyline.decode("_p~iF~ps|U_", precision = 5)
    }

    companion object {
        /** Reference encoder, used only to build test data. */
        fun encode(points: List<GeoPoint>, precision: Int): String {
            val factor = Math.pow(10.0, precision.toDouble())
            val sb = StringBuilder()
            var pLat = 0L
            var pLon = 0L
            for (p in points) {
                val lat = (p.lat * factor).roundToLong()
                val lon = (p.lon * factor).roundToLong()
                writeValue(sb, lat - pLat)
                writeValue(sb, lon - pLon)
                pLat = lat
                pLon = lon
            }
            return sb.toString()
        }

        private fun writeValue(sb: StringBuilder, value: Long) {
            var v = if (value < 0) (value shl 1).inv() else value shl 1
            while (v >= 0x20) {
                sb.append(((0x20 or (v and 0x1f).toInt()) + 63).toChar())
                v = v shr 5
            }
            sb.append((v.toInt() + 63).toChar())
        }
    }
}
