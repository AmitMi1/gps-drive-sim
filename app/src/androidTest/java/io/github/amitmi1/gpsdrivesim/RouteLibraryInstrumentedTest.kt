package io.github.amitmi1.gpsdrivesim

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.GpxParser
import io.github.amitmi1.gpsdrivesim.core.GpxWriter
import io.github.amitmi1.gpsdrivesim.route.PlannedRoute
import io.github.amitmi1.gpsdrivesim.route.RouteFile
import io.github.amitmi1.gpsdrivesim.route.RouteLibrary
import io.github.amitmi1.gpsdrivesim.route.RouteSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Saved routes, recent drives and the route file format. Uses a folder of its own, never the user's routes. */
@RunWith(AndroidJUnit4::class)
class RouteLibraryInstrumentedTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var folder: File

    private fun route(name: String, lat0: Double, source: RouteSource = RouteSource.Road) =
        PlannedRoute(name, source, listOf(GeoPoint(lat0, 34.78, 10.0), GeoPoint(lat0 + 0.01, 34.79, 12.5), GeoPoint(lat0 + 0.02, 34.785)), 600.0)

    @Before
    fun setUp() {
        folder = File(context.cacheDir, "route-library-test").apply { deleteRecursively(); mkdirs() }
        RouteLibrary.useFolderForTests(context, folder)
    }

    @After
    fun tearDown() {
        RouteLibrary.useFolderForTests(context, null)
        folder.deleteRecursively()
    }

    @Test
    fun aRouteSavedByTheEarlierVersionStillReads() {
        // The v1 format of selected_route.txt written by earlier versions.
        val f = File(folder, "old.txt")
        f.writeText("v1\tRoad\t612.5\tOld route\n32.0700000,34.7800000\n32.0800000,34.7900000,15.00\n")
        val r = RouteFile.read(f)!!
        assertEquals("Old route", r.name)
        assertEquals(RouteSource.Road, r.source)
        assertEquals(612.5, r.estimatedDurationSeconds!!, 1e-9)
        assertEquals(2, r.points.size)
        assertEquals(15.0, r.points[1].altitude!!, 1e-9)
    }

    @Test
    fun saveRenameUseAndDelete() {
        val saved = RouteLibrary.save(context, route("Home → Work", 32.07))
        assertNotNull(saved)
        assertEquals(1, RouteLibrary.saved.value.size)
        // The same points again: not a second copy.
        RouteLibrary.save(context, route("Home → Work", 32.07))
        assertEquals(1, RouteLibrary.saved.value.size)
        assertTrue(RouteLibrary.isSaved(route("x", 32.07)))

        RouteLibrary.rename(context, saved!!.id, "Commute")
        val entry = RouteLibrary.saved.value.single()
        assertEquals("Commute", entry.name)
        val loaded = RouteLibrary.load(context, entry)!!
        assertEquals("Commute", loaded.name)
        assertEquals(3, loaded.points.size)
        assertEquals(12.5, loaded.points[1].altitude!!, 0.01)
        assertEquals(route("x", 32.07).lengthMeters, entry.lengthMeters!!, 0.5)

        RouteLibrary.delete(context, entry.id)
        assertTrue(RouteLibrary.saved.value.isEmpty())
        assertFalse(RouteLibrary.isSaved(route("x", 32.07)))
    }

    @Test
    fun recentDrivesKeepTheLastTenNewestFirstWithoutRepeats() {
        repeat(12) { i -> RouteLibrary.addRecent(context, route("Drive $i", 30.0 + i)) }
        val recent = RouteLibrary.recent.value
        assertEquals(RouteLibrary.MAX_RECENT, recent.size)
        assertEquals("Drive 11", recent.first().name)
        assertEquals("Drive 2", recent.last().name)
        // Driving one again moves it to the top instead of listing it twice.
        RouteLibrary.addRecent(context, route("Drive 5", 35.0))
        assertEquals(RouteLibrary.MAX_RECENT, RouteLibrary.recent.value.size)
        assertEquals("Drive 5", RouteLibrary.recent.value.first().name)
        assertEquals(1, RouteLibrary.recent.value.count { it.name == "Drive 5" })
    }

    @Test
    fun gpxExportReadsBackToTheSameRoute() {
        val r = route("Export me", 32.07, RouteSource.Gpx)
        val back = GpxParser.parse(GpxWriter.toString(r.name, r.points))
        assertEquals(r.points.size, back.points.size)
        assertEquals(r.lengthMeters, PlannedRoute("b", RouteSource.Gpx, back.points).lengthMeters, 0.05)
    }
}
