package io.github.amitmi1.gpsdrivesim.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NominatimTest {
    private var now = 0L
    private val sleeps = mutableListOf<Long>()
    private fun geocoder(fetcher: HttpFetcher) =
        NominatimGeocoder("https://nominatim.example/", fetcher, clockMillis = { now }, sleepMillis = { sleeps.add(it); now += it })

    private val body = """[
        {"place_id":1,"lat":"32.0853","lon":"34.7818","display_name":"Tel Aviv-Yafo, Israel"},
        {"place_id":2,"lat":"bad","lon":"1"},
        {"place_id":3,"lat":"31.7683","lon":"35.2137","display_name":"Jerusalem, Israel"}
    ]"""

    @Test
    fun encodesQueryAndParsesPlaces() {
        val urls = mutableListOf<String>()
        val r = geocoder { urls.add(it); HttpResponse(200, body) }.search(" Tel Aviv & Yafo ") as SearchResult.Found
        assertEquals("https://nominatim.example/search?format=jsonv2&limit=5&q=Tel+Aviv+%26+Yafo", urls.single())
        assertEquals(2, r.places.size)
        assertEquals("Tel Aviv-Yafo, Israel", r.places[0].name)
        assertEquals(32.0853, r.places[0].point.lat, 1e-9)
    }

    @Test
    fun reportsNoResultsAndErrors() {
        assertTrue(geocoder { HttpResponse(200, "[]") }.search("nowhere") is SearchResult.Failed)
        val limited = geocoder { HttpResponse(429, "") }.search("x y") as SearchResult.Failed
        assertTrue(limited.message.contains("rate limit"))
        assertTrue(geocoder { throw java.io.IOException("offline") }.search("abc") is SearchResult.Failed)
        assertTrue(geocoder { HttpResponse(200, "<html>") }.search("abc") is SearchResult.Failed)
    }

    @Test
    fun ignoresTooShortQueriesWithoutARequest() {
        var calls = 0
        assertTrue(geocoder { calls++; HttpResponse(200, body) }.search(" a ") is SearchResult.Failed)
        assertEquals(0, calls)
    }

    @Test
    fun keepsAtMostOneRequestPerSecond() {
        val g = geocoder { HttpResponse(200, body) }
        g.search("first")
        now += 200
        g.search("second")
        assertEquals(listOf(900L), sleeps)
    }
}
