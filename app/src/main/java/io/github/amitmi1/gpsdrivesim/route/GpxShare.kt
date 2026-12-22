package io.github.amitmi1.gpsdrivesim.route

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.amitmi1.gpsdrivesim.core.GpxWriter
import java.io.File

/** Exports a route to a GPX file and offers it through the Android share sheet. */
object GpxShare {
    /** Writes [route] and opens the share sheet. Returns an error message, or null on success. */
    fun share(context: Context, route: PlannedRoute): String? = try {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        // Only the latest export is kept; the receiving app copies what it needs.
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, GpxWriter.fileName(route.name))
        file.bufferedWriter().use { GpxWriter.write(route.name, route.points, it) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/gpx+xml")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, route.name)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share route as GPX").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: Exception) {
        "Could not export the route: ${e.message}"
    }
}
