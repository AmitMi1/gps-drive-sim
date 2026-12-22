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

    /**
     * File writes run on one background thread, in the order they were asked for: a route can have
     * tens of thousands of points, too many to write on the main thread.
     */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "route-store").apply { isDaemon = true } }

    fun select(context: Context, route: PlannedRoute) {
        _selected.value = route
        loaded = true
        val file = File(context.filesDir, FILE)
        writer.execute {
            runCatching { write(file, route) }.onFailure { Log.w(TAG, "Could not save route", it) }
        }
    }

    /** Forgets the selected route, also on disk. */
    fun clear(context: Context) {
        _selected.value = null
        loaded = true
        val file = File(context.filesDir, FILE)
        writer.execute { file.delete() }
    }

    /** For tests: replace the selection without touching the saved file. */
    fun selectInMemory(route: PlannedRoute?) {
        _selected.value = route
        loaded = true
    }

    private fun write(file: File, route: PlannedRoute) = RouteFile.write(file, route)

    private fun read(file: File): PlannedRoute? = RouteFile.read(file)
}

/**
 * The file format of a stored route: a tab-separated header, then one "lat,lon[,alt]" line per
 * point. v1 (the first app versions): "v1, source, duration or -, name". v2 adds the length and
 * the time it was stored, so a list of routes can be shown without reading every point:
 * "v2, source, duration or -, length in m, stored at (ms), name".
 */
object RouteFile {
    class Header(val source: RouteSource, val durationSeconds: Double?, val lengthMeters: Double?, val storedAtMillis: Long?, val name: String)

    fun write(file: File, route: PlannedRoute, storedAtMillis: Long = System.currentTimeMillis()) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.bufferedWriter().use { w ->
            w.write(
                "v2\t${route.source}\t${route.estimatedDurationSeconds ?: "-"}\t" +
                    String.format(Locale.ROOT, "%.1f", route.lengthMeters) +
                    "\t$storedAtMillis\t${clean(route.name)}\n",
            )
            for (p in route.points) {
                w.write(String.format(Locale.ROOT, "%.7f,%.7f", p.lat, p.lon))
                if (p.altitude != null) w.write(String.format(Locale.ROOT, ",%.2f", p.altitude))
                w.write("\n")
            }
        }
        if (!tmp.renameTo(file)) throw java.io.IOException("rename failed")
    }

    /** Reads only the first line. */
    fun readHeader(file: File): Header? {
        if (!file.exists()) return null
        val line = file.bufferedReader().use { it.readLine() } ?: return null
        return parseHeader(line)
    }

    fun read(file: File): PlannedRoute? {
        if (!file.exists()) return null
        val lines = file.readLines()
        val header = lines.firstOrNull()?.let(::parseHeader) ?: return null
        val points = lines.drop(1).filter { it.isNotBlank() }.map { line ->
            val f = line.split(',')
            GeoPoint(f[0].toDouble(), f[1].toDouble(), f.getOrNull(2)?.toDouble())
        }
        return PlannedRoute(header.name, header.source, points, header.durationSeconds)
    }

    /** Rewrites only the name. */
    fun rename(file: File, name: String) {
        val route = read(file) ?: return
        val at = readHeader(file)?.storedAtMillis ?: System.currentTimeMillis()
        write(file, PlannedRoute(name, route.source, route.points, route.estimatedDurationSeconds), at)
    }

    private fun parseHeader(line: String): Header? {
        val f = line.split('\t')
        return runCatching {
            when (f.firstOrNull()) {
                "v1" -> if (f.size < 4) null else
                    Header(RouteSource.valueOf(f[1]), f[2].toDoubleOrNull(), null, null, line.split('\t', limit = 4)[3])
                "v2" -> if (f.size < 6) null else
                    Header(RouteSource.valueOf(f[1]), f[2].toDoubleOrNull(), f[3].toDoubleOrNull(), f[4].toLongOrNull(), line.split('\t', limit = 6)[5])
                else -> null
            }
        }.getOrNull()
    }

    private fun clean(name: String) = name.replace('\n', ' ').replace('\t', ' ').replace('\r', ' ')
}
