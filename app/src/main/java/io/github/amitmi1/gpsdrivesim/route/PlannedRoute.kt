package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import android.util.Log
import io.github.amitmi1.gpsdrivesim.core.GeoPoint
import io.github.amitmi1.gpsdrivesim.core.Route
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

enum class RouteSource { Road, StraightLine, Gpx }

/** The route chosen for the next drive. */
class PlannedRoute(
    val name: String,
    val source: RouteSource,
    points: List<GeoPoint>,
    /** Travel time the routing server estimated, for display only. */
    val estimatedDurationSeconds: Double? = null,
) {
    val route = Route(points)
    val points: List<GeoPoint> get() = route.points
    val lengthMeters: Double get() = route.lengthMeters
    val hasElevation: Boolean get() = points.any { it.altitude != null }
}

/**
 * Holds the selected route in memory and in a small file, so it survives app restarts.
 * Routes can have thousands of points, too many for an Intent, so the service reads them here.
 */
object RouteStore {
    private const val TAG = "RouteStore"
    private const val FILE = "selected_route.txt"
    private val _selected = MutableStateFlow<PlannedRoute?>(null)
    val selected: StateFlow<PlannedRoute?> = _selected.asStateFlow()
    @Volatile private var loaded = false

    /** Loads the saved route once per process. Cheap to call repeatedly. */
    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            loaded = true
            if (_selected.value == null) _selected.value = runCatching { read(File(context.filesDir, FILE)) }
                .onFailure { Log.w(TAG, "Could not read saved route", it) }
                .getOrNull()
        }
    }

    fun select(context: Context, route: PlannedRoute) {
        _selected.value = route
        loaded = true
        runCatching { write(File(context.filesDir, FILE), route) }
            .onFailure { Log.w(TAG, "Could not save route", it) }
    }

    /** Forgets the selected route, also on disk. */
    fun clear(context: Context) {
        _selected.value = null
        loaded = true
        File(context.filesDir, FILE).delete()
    }

    /** For tests: replace the selection without touching the saved file. */
    fun selectInMemory(route: PlannedRoute?) {
        _selected.value = route
        loaded = true
    }

    // Format: "v1\t<source>\t<duration or ->\t<name>" then one "lat,lon[,alt]" line per point.
    private fun write(file: File, route: PlannedRoute) {
        val tmp = File(file.parentFile, "$FILE.tmp")
        tmp.bufferedWriter().use { w ->
            w.write("v1\t${route.source}\t${route.estimatedDurationSeconds ?: "-"}\t${route.name.replace('\n', ' ')}\n")
            for (p in route.points) {
                w.write(String.format(Locale.ROOT, "%.7f,%.7f", p.lat, p.lon))
                if (p.altitude != null) w.write(String.format(Locale.ROOT, ",%.2f", p.altitude))
                w.write("\n")
            }
        }
        if (!tmp.renameTo(file)) throw java.io.IOException("rename failed")
    }

    private fun read(file: File): PlannedRoute? {
        if (!file.exists()) return null
        val lines = file.readLines()
        val header = lines.firstOrNull()?.split('\t', limit = 4) ?: return null
        if (header.size < 4 || header[0] != "v1") return null
        val points = lines.drop(1).filter { it.isNotBlank() }.map { line ->
            val f = line.split(',')
            GeoPoint(f[0].toDouble(), f[1].toDouble(), f.getOrNull(2)?.toDouble())
        }
        return PlannedRoute(header[3], RouteSource.valueOf(header[1]), points, header[2].toDoubleOrNull())
    }
}
