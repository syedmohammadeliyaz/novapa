package com.nova.assistant.actions

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.nova.assistant.data.Settings

/** Resolves spoken app names to launch intents and enforces the finance blocklist. */
class AppLauncher(private val context: Context) {

    private val pm: PackageManager = context.packageManager
    private val settings = Settings.get(context)

    /** Common spoken-name -> package hints. Falls back to label search. */
    private val aliases = mapOf(
        "gmail" to "com.google.android.gm",
        "vlc" to "org.videolan.vlc",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "maps" to "com.google.android.apps.maps",
        "whatsapp" to "com.whatsapp",
        "spotify" to "com.spotify.music",
        "camera" to "com.android.camera2",
        "settings" to "com.android.settings",
        "calendar" to "com.google.android.calendar",
        "photos" to "com.google.android.apps.photos",
        "messages" to "com.google.android.apps.messaging"
    )

    fun isBlocked(pkg: String): Boolean = pkg in settings.blockedPackages

    /** Returns a spoken result string. */
    fun open(spokenName: String): String {
        val name = spokenName.trim().lowercase()
        if (name.isBlank()) return "Which app should I open?"

        val pkg = resolve(name) ?: return "I couldn't find an app called $spokenName."

        if (isBlocked(pkg)) {
            return "I'm not allowed to open financial apps."
        }

        val launch = pm.getLaunchIntentForPackage(pkg)
            ?: return "I found $spokenName but it can't be opened."
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launch)
        return "Opening $spokenName."
    }

    private fun resolve(name: String): String? {
        aliases[name]?.let { return it }
        // Search installed apps by visible label.
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
        for (info in apps) {
            val label = info.loadLabel(pm).toString().lowercase()
            if (label == name || label.contains(name)) {
                return info.activityInfo.packageName
            }
        }
        return null
    }
}
