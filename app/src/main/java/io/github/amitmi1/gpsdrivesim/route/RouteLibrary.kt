package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.Locale

/** A route in the library, as listed: enough to show it without reading its points. */
data class StoredRoute(
    val id: String,
    val name: String,
    val source: RouteSource,
    val lengthMeters: Double?,
    val storedAtMillis: Long,
    /** Same points as another route: used to avoid saving or listing the same route twice. */
    val key: String,
)

/**
 * Saved routes (kept until deleted) and recent drives (the last [MAX_RECENT] routes driven), each
 * a file under the app's files folder. Separate from [RouteStore], which holds the route chosen
 * for the next drive; choosing one from here copies it there.
 */
object RouteLibrary {
    private const val TAG = "RouteLibrary"
    const val MAX_RECENT = 10
    private const val SAVED_DIR = "routes/saved"
    private const val RECENT_DIR = "routes/recent"

    private val _saved = MutableStateFlow<List<StoredRoute>>(emptyList())
    private val _recent = MutableStateFlow<List<StoredRoute>>(emptyList())
    /** Newest first. */
    val saved: StateFlow<List<StoredRoute>> = _saved.asStateFlow()
    /** Newest first. */
    val recent: StateFlow<List<StoredRoute>> = _recent.asStateFlow()
    @Volatile private var loaded = false

    /** For tests: keep the library in this folder instead of the app's, and read it again. */
    fun useFolderForTests(context: Context, folder: File?) {
        root = folder
        reload(context)
        loaded = true
    }
    private var root: File? = null

    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            reload(context)
            loaded = true
        }
    }

    /** Saves [route] under [name]. A route with the same points already saved is renamed instead. */
    fun save(context: Context, route: PlannedRoute, name: String = route.name): StoredRoute? {
        init(context)
        val key = keyOf(route)
        _saved.value.firstOrNull { it.key == key }?.let { existing ->
            if (existing.name != name) rename(context, existing.id, name)
            return _saved.value.firstOrNull { it.id == existing.id }
        }
        val id = newId()
        return runCatching {
            RouteFile.write(file(context, SAVED_DIR, id), PlannedRoute(name, route.source, route.points, route.estimatedDurationSeconds), id.toLong())
            reload(context)
            _saved.value.firstOrNull { it.id == id }
        }.onFailure { Log.w(TAG, "Could not save route", it) }.getOrNull()
    }

    /** Records [route] as just driven: it moves to the top, and the oldest beyond [MAX_RECENT] go. */
    fun addRecent(context: Context, route: PlannedRoute) {
        init(context)
        val key = keyOf(route)
        runCatching {
            _recent.value.filter { it.key == key }.forEach { file(context, RECENT_DIR, it.id).delete() }
            val id = newId()
            RouteFile.write(file(context, RECENT_DIR, id), route, id.toLong())
            reload(context)
            _recent.value.drop(MAX_RECENT).forEach { file(context, RECENT_DIR, it.id).delete() }
            reload(context)
        }.onFailure { Log.w(TAG, "Could not record recent drive", it) }
    }

    fun rename(context: Context, id: String, name: String) {
        val clean = name.trim().ifEmpty { return }
        runCatching { RouteFile.rename(file(context, SAVED_DIR, id), clean) }
            .onFailure { Log.w(TAG, "Could not rename route", it) }
        reload(context)
    }

    fun delete(context: Context, id: String) {
        file(context, SAVED_DIR, id).delete()
        reload(context)
    }

    /** Reads a saved or recent route's points. */
    fun load(context: Context, entry: StoredRoute): PlannedRoute? {
        val dir = if (_saved.value.any { it.id == entry.id }) SAVED_DIR else RECENT_DIR
        return runCatching { RouteFile.read(file(context, dir, entry.id)) }
            .onFailure { Log.w(TAG, "Could not read route", it) }.getOrNull()
    }

    /** Whether a route with the same points is saved. */
    fun isSaved(route: PlannedRoute): Boolean = keyOf(route).let { k -> _saved.value.any { it.key == k } }

    private fun reload(context: Context) {
        _saved.value = list(context, SAVED_DIR)
        _recent.value = list(context, RECENT_DIR)
    }

    private fun list(context: Context, dir: String): List<StoredRoute> {
        val files = File(root ?: context.filesDir, dir).listFiles { f -> f.name.endsWith(".txt") } ?: return emptyList()
        return files.mapNotNull { f ->
            runCatching {
                val h = RouteFile.readHeader(f) ?: return@runCatching null
                val id = f.name.removeSuffix(".txt")
                StoredRoute(id, h.name, h.source, h.lengthMeters, h.storedAtMillis ?: f.lastModified(), keyOf(f))
            }.getOrNull()
        }.sortedByDescending { it.storedAtMillis }
    }

    private fun file(context: Context, dir: String, id: String) = File(File(root ?: context.filesDir, dir), "$id.txt")

    // Ids are times, made unique if two come in the same millisecond.
    private var lastId = 0L
    @Synchronized private fun newId(): String {
        lastId = maxOf(System.currentTimeMillis(), lastId + 1)
        return lastId.toString()
    }

    private fun keyOf(route: PlannedRoute): String {
        val p = route.points
        return key(p.size, p.first().lat, p.first().lon, p.last().lat, p.last().lon)
    }

    /** The same key as [keyOf], from the file's points. */
    private fun keyOf(f: File): String {
        val lines = f.readLines().drop(1).filter { it.isNotBlank() }
        fun pt(s: String) = s.split(',').let { it[0].toDouble() to it[1].toDouble() }
        val a = pt(lines.first()); val b = pt(lines.last())
        return key(lines.size, a.first, a.second, b.first, b.second)
    }

    // Points are stored with 7 decimals; 6 here so a stored route matches the one it came from.
    private fun key(n: Int, lat0: Double, lon0: Double, lat1: Double, lon1: Double) =
        String.format(Locale.ROOT, "%d|%.6f,%.6f|%.6f,%.6f", n, lat0, lon0, lat1, lon1)
}
