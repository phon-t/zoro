package app.zoro.agent.actuator

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import kotlinx.coroutines.delay
import uniffi.zoro_core.AgentAction
import uniffi.zoro_core.MediaControlKind
import uniffi.zoro_core.MemoryNote
import uniffi.zoro_core.SystemToggleKind

/**
 * Outcome of executing one action on the device.
 * [dispatched] = the platform accepted the action. It is NOT the same as verified:
 * verification happens afterwards via UI-tree/screenshot diff when Accessibility is on.
 */
data class ExecResult(
    val dispatched: Boolean,
    val message: String,
    /** True for actions that change the screen and should be checked with a before/after diff. */
    val verifiable: Boolean = true,
    /** Set when Android does not allow apps to do this silently (e.g. Wi-Fi on Android 10+). */
    val needsUserFinish: Boolean = false
)

/**
 * Maps core [AgentAction]s onto real Android APIs.
 * Safety confirmation has ALREADY happened in the controller before this is called.
 */
class ActionExecutor(
    private val context: Context,
    private val accessibility: () -> ZoroAccessibilityService? = { ZoroAccessibilityService.instance }
) {
    private val torchState = mutableMapOf<String, Boolean>()

    suspend fun execute(action: AgentAction, memory: List<MemoryNote> = emptyList()): ExecResult {
        return try {
            when (action) {
                is AgentAction.LaunchApp -> launchApp(action.appName, action.packageHint)
                is AgentAction.OpenUrl -> startView(Uri.parse(action.url), "Opened ${action.url}.")
                is AgentAction.WebSearch -> webSearch(action.query)
                is AgentAction.CallContact -> dial(resolveRecipient(action.recipient, memory), action.recipient)
                is AgentAction.SendMessage -> composeMessage(action, memory)
                is AgentAction.SetTimer -> startIntent(
                    Intent(AlarmClock.ACTION_SET_TIMER).apply {
                        putExtra(AlarmClock.EXTRA_LENGTH, action.seconds.toInt())
                        putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    },
                    "Timer set for ${formatDuration(action.seconds.toInt())}.",
                    verifiable = false
                )
                is AgentAction.SetAlarm -> startIntent(
                    Intent(AlarmClock.ACTION_SET_ALARM).apply {
                        putExtra(AlarmClock.EXTRA_HOUR, action.hour.toInt())
                        putExtra(AlarmClock.EXTRA_MINUTES, action.minute.toInt())
                        putExtra(AlarmClock.EXTRA_MESSAGE, action.label)
                        putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                    },
                    "Alarm set for %02d:%02d.".format(action.hour.toInt(), action.minute.toInt()),
                    verifiable = false
                )
                is AgentAction.SetReminder -> startIntent(
                    Intent(Intent.ACTION_INSERT).apply {
                        data = CalendarContract.Events.CONTENT_URI
                        putExtra(CalendarContract.Events.TITLE, action.title)
                    },
                    "Reminder drafted in your calendar — tap Save to keep it.",
                    needsUserFinish = true
                )
                is AgentAction.ToggleSetting -> toggle(action.setting, action.enable)
                is AgentAction.AdjustMedia -> adjustMedia(action.kind, action.percent?.toInt())
                is AgentAction.GlobalAction -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performZoroGlobalAction(action.kind)
                    ExecResult(ok, if (ok) "Done." else "Android refused that system action.")
                }
                is AgentAction.Tap -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performTap(action.x, action.y)
                    ExecResult(ok, if (ok) "Tapped ${action.targetLabel.ifBlank { "target" }}." else "Tap was cancelled by the system.")
                }
                is AgentAction.LongPress -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performLongPress(action.x, action.y)
                    ExecResult(ok, if (ok) "Long-pressed ${action.targetLabel}." else "Long press was cancelled.")
                }
                is AgentAction.Swipe -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performSwipe(action.startX, action.startY, action.endX, action.endY, action.durationMs.toLong())
                    ExecResult(ok, if (ok) "Scrolled." else "Swipe was cancelled.")
                }
                is AgentAction.TypeText -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performTypeText(
                        text = action.text,
                        targetNodeId = action.targetNodeId,
                        clearFirst = action.clearFirst,
                        submit = action.submit
                    )
                    ExecResult(ok, if (ok) "Typed \"${action.text}\"." else "No text field is focused — tap a field first.")
                }
                is AgentAction.Backspace -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performBackspace(action.count.toInt())
                    ExecResult(ok, if (ok) "Deleted." else "No text field is focused.")
                }
                is AgentAction.ClearField -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performClearField(action.targetNodeId)
                    ExecResult(ok, if (ok) "Cleared text field." else "No text field is focused.")
                }
                is AgentAction.PressEnter -> {
                    val svc = accessibility() ?: return needsAccessibility()
                    val ok = svc.performPressEnter()
                    ExecResult(ok, if (ok) "Submitted." else "Couldn't submit on this keyboard.")
                }
                is AgentAction.ShellOrDeepLink -> {
                    // No root shell on stock Android: only URI routes are supported.
                    val uri = action.uriOrCommand.trim()
                    if (uri.contains("://") || uri.contains(":")) {
                        startView(Uri.parse(uri), "Opened link.")
                    } else {
                        ExecResult(false, "Shell commands aren't available on a normal phone. I can do it through the screen instead.", verifiable = false)
                    }
                }
                is AgentAction.Wait -> {
                    delay(action.ms.toLong().coerceIn(100, 5000))
                    ExecResult(true, "Waited.", verifiable = false)
                }
                is AgentAction.CropZoom,
                is AgentAction.Annotate,
                is AgentAction.AskUser,
                is AgentAction.HandToUser,
                is AgentAction.Complete,
                is AgentAction.Refuse -> ExecResult(true, "", verifiable = false)
            }
        } catch (e: SecurityException) {
            ExecResult(false, "Android blocked that (${e.javaClass.simpleName}). Check permissions in Settings › Diagnostics.", verifiable = false)
        } finally {
            accessibility()?.markOwnActionFinished()
        }
    }

    private fun needsAccessibility() = ExecResult(
        dispatched = false,
        message = "I need Accessibility turned on to tap and type for you. Open Settings › Permissions.",
        verifiable = false
    )

    private fun launchApp(appName: String, packageHint: String?): ExecResult {
        val pm = context.packageManager
        val pkg = packageHint?.takeIf { isInstalled(it) } ?: findPackageByLabel(appName)
        val intent = pkg?.let { pm.getLaunchIntentForPackage(it) }
        return if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            context.startActivity(intent)
            ExecResult(true, "Opened $appName.")
        } else if (appName.equals("youtube", ignoreCase = true)) {
            startView(Uri.parse("https://m.youtube.com"), "YouTube app isn't installed — opened it in the browser.")
        } else {
            ExecResult(false, "I couldn't find an app called \"$appName\" on this phone.", verifiable = false)
        }
    }

    private fun isInstalled(pkg: String): Boolean = try {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    } catch (_: PackageManager.NameNotFoundException) {
        false
    }

    private fun findPackageByLabel(appName: String): String? {
        val pm = context.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val target = appName.trim().lowercase()
        val apps = pm.queryIntentActivities(launcher, 0)
        val exact = apps.firstOrNull { it.loadLabel(pm).toString().lowercase() == target }
        val partial = exact ?: apps.firstOrNull { it.loadLabel(pm).toString().lowercase().contains(target) }
        return partial?.activityInfo?.packageName
    }

    private fun webSearch(query: String): ExecResult {
        val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            ExecResult(true, "Searching for \"$query\".")
        } catch (_: ActivityNotFoundException) {
            startView(Uri.parse("https://www.google.com/search?q=" + Uri.encode(query)), "Searching for \"$query\".")
        }
    }

    private fun dial(number: String?, displayName: String): ExecResult {
        val uri = if (number != null) Uri.parse("tel:" + Uri.encode(number)) else Uri.parse("tel:")
        val msg = if (number != null) {
            "Dialer is ready for $displayName — press call when you're ready."
        } else {
            "I don't know $displayName's number yet. Add it in Memory (\"$displayName = number\") — dialer opened."
        }
        return startIntent(Intent(Intent.ACTION_DIAL, uri), msg, needsUserFinish = true)
    }

    private suspend fun composeMessage(action: AgentAction.SendMessage, memory: List<MemoryNote>): ExecResult {
        val number = resolveRecipient(action.recipient, memory)
            ?: return ExecResult(
                false,
                "Which ${action.recipient}? I don't have a number saved. Add it in Memory or tell me the contact.",
                verifiable = false
            )
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(number))).apply {
            putExtra("sms_body", action.body)
        }
        val opened = startIntent(intent, "Message drafted to ${action.recipient}.")
        if (!opened.dispatched) return opened

        // The user already confirmed this exact recipient + body, so press Send via Accessibility if available.
        val svc = accessibility()
            ?: return opened.copy(message = "Message drafted to ${action.recipient} — tap Send to finish.", needsUserFinish = true)
        delay(1200)
        val snap = svc.captureScreenSnapshot(forceRefresh = true)
        val send = uniffi.zoro_core.groundTargetInUiTree(snap, "Send")
            ?: uniffi.zoro_core.groundTargetInUiTree(snap, "send_message")
        return if (send != null && svc.performTap(send.x, send.y)) {
            ExecResult(true, "Sent to ${action.recipient}.")
        } else {
            ExecResult(true, "Message drafted to ${action.recipient} — I couldn't find Send, please tap it.", needsUserFinish = true)
        }
    }

    private fun toggle(setting: SystemToggleKind, enable: Boolean?): ExecResult = when (setting) {
        SystemToggleKind.FLASHLIGHT -> {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (id == null) {
                ExecResult(false, "This phone has no flashlight.", verifiable = false)
            } else {
                val target = enable ?: !(torchState[id] ?: false)
                cm.setTorchMode(id, target)
                torchState[id] = target
                ExecResult(true, "Flashlight ${if (target) "on" else "off"}.", verifiable = false)
            }
        }
        // Android 10+ does not let apps flip these silently: open the system panel honestly.
        SystemToggleKind.WIFI -> openPanel(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS,
            "Wi-Fi"
        )
        SystemToggleKind.BLUETOOTH -> openPanel(Settings.ACTION_BLUETOOTH_SETTINGS, "Bluetooth")
        SystemToggleKind.AIRPLANE_MODE -> openPanel(Settings.ACTION_AIRPLANE_MODE_SETTINGS, "Airplane mode")
        SystemToggleKind.DO_NOT_DISTURB -> openPanel(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS, "Do Not Disturb")
    }

    private fun openPanel(action: String, label: String): ExecResult {
        val res = startIntent(Intent(action), "", needsUserFinish = true)
        return if (res.dispatched) {
            res.copy(message = "Android only lets you flip $label yourself — I opened the switch for you.")
        } else {
            res.copy(message = "Couldn't open $label settings on this phone.")
        }
    }

    private fun adjustMedia(kind: MediaControlKind, percent: Int?): ExecResult {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        return when (kind) {
            MediaControlKind.VOLUME_UP -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
                ExecResult(true, "Volume up.", verifiable = false)
            }
            MediaControlKind.VOLUME_DOWN -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                ExecResult(true, "Volume down.", verifiable = false)
            }
            MediaControlKind.MUTE -> {
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
                ExecResult(true, "Media muted.", verifiable = false)
            }
            MediaControlKind.BRIGHTNESS_UP, MediaControlKind.BRIGHTNESS_DOWN, MediaControlKind.BRIGHTNESS_SET -> {
                if (!Settings.System.canWrite(context)) {
                    startIntent(
                        Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")),
                        "",
                        verifiable = false
                    )
                    return ExecResult(false, "Brightness needs the \"Modify system settings\" permission — I opened it for you.", verifiable = false, needsUserFinish = true)
                }
                val cr = context.contentResolver
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                val current = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
                val target = when (kind) {
                    MediaControlKind.BRIGHTNESS_UP -> current + 40
                    MediaControlKind.BRIGHTNESS_DOWN -> current - 40
                    else -> ((percent ?: 50) * 255) / 100
                }.coerceIn(5, 255)
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, target)
                ExecResult(true, "Brightness set to ${(target * 100) / 255}%.", verifiable = false)
            }
        }
    }

    private fun startView(uri: Uri, message: String): ExecResult =
        startIntent(Intent(Intent.ACTION_VIEW, uri), message)

    private fun startIntent(
        intent: Intent,
        message: String,
        verifiable: Boolean = true,
        needsUserFinish: Boolean = false
    ): ExecResult = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        ExecResult(true, message, verifiable, needsUserFinish)
    } catch (_: ActivityNotFoundException) {
        ExecResult(false, "No app on this phone can handle that.", verifiable = false)
    }

    companion object {
        /** Resolves "mom" → a phone number using the user's memory notes, or returns a raw number. */
        fun resolveRecipient(recipient: String, memory: List<MemoryNote>): String? {
            val trimmed = recipient.trim()
            val digits = trimmed.filter { it.isDigit() || it == '+' }
            if (digits.count { it.isDigit() } >= 5 && digits.length >= trimmed.length - 3) return digits
            val note = memory.firstOrNull { it.key.trim().equals(trimmed, ignoreCase = true) }
                ?: return null
            val numberRegex = Regex("""\+?[0-9][0-9\-\s()]{4,}[0-9]""")
            return numberRegex.find(note.value)?.value?.filter { it.isDigit() || it == '+' }
        }

        fun formatDuration(seconds: Int): String = when {
            seconds >= 3600 && seconds % 3600 == 0 -> "${seconds / 3600} h"
            seconds >= 60 && seconds % 60 == 0 -> "${seconds / 60} min"
            else -> "$seconds s"
        }
    }
}
