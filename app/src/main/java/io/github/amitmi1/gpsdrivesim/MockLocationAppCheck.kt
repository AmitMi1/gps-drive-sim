package io.github.amitmi1.gpsdrivesim

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings

object MockLocationAppCheck {
    /** True when this app is chosen under Developer options > Select mock location app. */
    fun isSelected(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        // Still the documented way to read another op's mode for our own uid on API 29+.
        @Suppress("DEPRECATION")
        val mode = appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_MOCK_LOCATION, Process.myUid(), context.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun developerOptionsIntent() =
        Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
