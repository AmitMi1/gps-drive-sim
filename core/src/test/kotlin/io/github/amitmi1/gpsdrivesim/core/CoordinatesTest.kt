package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CoordinatesTest {
    @Test
    fun parsesCommonForms() {
        for (text in listOf("32.0853, 34.7818", "32.0853,34.7818", " 32.0853 34.7818 ", "32.0853°, 34.7818°", "32.0853;34.7818")) {
            val p = Coordinates.parse(text)!!
            assertEquals(text, 32.0853, p.lat, 1e-9)
            assertEquals(text, 34.7818, p.lon, 1e-9)
        }
        val south = Coordinates.parse("-33.8688, 151.2093")!!
        assertEquals(-33.8688, south.lat, 1e-9)
    }

    @Test
    fun rejectsInvalidInput() {
        for (text in listOf("", "32.08", "abc, def", "91, 10", "10, 181", "32.08, 34.78, 5", "32,08 34,78x")) {
            assertNull(text, Coordinates.parse(text))
        }
    }
}
