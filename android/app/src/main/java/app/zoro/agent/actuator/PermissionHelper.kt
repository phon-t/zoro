package app.zoro.agent.actuator

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionStatusSnapshot(
    val accessibilityGranted: Boolean,
    val overlayGranted: Boolean,
    val screenshotReady: Boolean,
    val notificationsGranted: Boolean,
    val microphoneGranted: Boolean
) {
    fun grantedCount(): Int = listOf(
        accessibilityGranted,
        overlayGranted,
        screenshotReady,
        notificationsGranted,
        microphoneGranted
    ).count { it }

    fun summaryString(): String =
        "accessibility=$accessibilityGranted, overlay=$overlayGranted, " +
            "screenshot=$screenshotReady, notifications=$notificationsGranted, mic=$microphoneGranted"
}

object PermissionHelper {
    fun checkStatus(context: Context): PermissionStatusSnapshot {
        val acc = isAccessibilityEnabled(context)
        return PermissionStatusSnapshot(
            accessibilityGranted = acc,
            overlayGranted = Settings.canDrawOverlays(context),
            screenshotReady = ScreenCaptureManager.isProjectionActive() || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && acc),
            notificationsGranted = isNotificationsGranted(context),
            microphoneGranted = isMicrophoneGranted(context)
        )
    }

    /**
     * Correctly checks both live service connection AND Settings.Secure short/full ComponentName formats
     * (fixes OEM ROMs like ColorOS/OxygenOS/OneUI that write `.actuator.ZoroAccessibilityService`).
     */
    fun isAccessibilityEnabled(context: Context): Boolean {
        if (ZoroAccessibilityService.instance != null || ZoroAccessibilityService.connected.value) return true
        val target = ComponentName(context, ZoroAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        return enabled.split(':').any { raw ->
            val parsed = ComponentName.unflattenFromString(raw.trim())
            parsed != null &&
                parsed.packageName == target.packageName &&
                parsed.className == target.className
        }
    }

    fun isNotificationsGranted(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isMicrophoneGranted(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun overlaySettingsIntent(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun notificationSettingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
