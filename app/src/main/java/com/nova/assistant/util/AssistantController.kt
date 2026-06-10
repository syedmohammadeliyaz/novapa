package com.nova.assistant.util

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nova.assistant.data.Settings
import com.nova.assistant.service.NovaAccessibilityService
import com.nova.assistant.service.NovaService

/**
 * Shared logic for permission checks and turning the assistant on/off, used by
 * both the orb screen and Settings so the ON/OFF state stays consistent.
 */
object AssistantController {

    fun hasMic(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun hasNotifications(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        else true

    fun hasAccessibility(): Boolean = NovaAccessibilityService.isReady()

    fun hasNotificationAccess(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    fun ignoresBatteryOptimizations(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    /** Permissions that MUST be granted before the assistant can run. */
    fun requiredGranted(ctx: Context): Boolean = hasMic(ctx) && hasNotifications(ctx)

    fun isRunning(ctx: Context): Boolean = Settings.get(ctx).serviceEnabled

    fun start(ctx: Context) {
        val svc = Intent(ctx, NovaService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(svc)
        else ctx.startService(svc)
    }

    fun stop(ctx: Context) {
        ctx.stopService(Intent(ctx, NovaService::class.java))
        Settings.get(ctx).serviceEnabled = false
    }

    fun openAccessibilitySettings(a: Activity) =
        a.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS))

    fun openNotificationAccess(a: Activity) =
        a.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))

    fun openAppDetails(a: Activity) {
        a.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS)
                .setData(android.net.Uri.parse("package:${a.packageName}"))
        )
    }

    fun openBatterySettings(a: Activity) =
        a.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}
