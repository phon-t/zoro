package app.zoro.agent

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import app.zoro.agent.agent.AgentController
import app.zoro.agent.data.ZoroPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import uniffi.zoro_core.CrashReport
import uniffi.zoro_core.ZoroEngine
import java.io.File
import java.util.UUID

/**
 * Process-wide runtime: one Rust engine, one preferences repository, one agent controller,
 * shared by the full app UI and the floating overlay.
 */
class ZoroApplication : Application() {

    lateinit var engine: ZoroEngine
        private set
    lateinit var prefs: ZoroPreferencesRepository
        private set
    lateinit var controller: AgentController
        private set

    private val _lastCrash = MutableStateFlow<CrashReport?>(null)
    /** Non-null when the previous run died without a clean exit (crash, ANR kill, OOM...). */
    val lastCrash: StateFlow<CrashReport?> = _lastCrash

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = ZoroPreferencesRepository(this)
        engine = ZoroEngine(File(filesDir, "zoro_core").absolutePath)

        // Unclean-exit detection: the core keeps a session lock file + breadcrumb ring buffer.
        val report = runCatching { engine.beginAppSession(UUID.randomUUID().toString()) }.getOrNull()
        if (report?.detectedUncleanExit == true) _lastCrash.value = report

        installCrashBreadcrumbHandler()
        createNotificationChannel()
        controller = AgentController(this, engine, prefs)
    }

    private fun installCrashBreadcrumbHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val top = error.stackTrace.take(4).joinToString(" < ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                engine.addBreadcrumb(
                    System.currentTimeMillis().toULong(),
                    "crash",
                    "${error.javaClass.simpleName} on ${thread.name}: ${error.message.orEmpty().take(160)} @ $top"
                )
            }.onFailure { Log.e("Zoro", "Failed to persist crash breadcrumb", it) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_OVERLAY, "Floating Zoro", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Keeps the floating chicken available over other apps."
                    setShowBadge(false)
                }
            )
        }
    }

    fun acknowledgeCrash() {
        _lastCrash.value = null
    }

    companion object {
        const val CHANNEL_OVERLAY = "zoro_overlay"
        lateinit var instance: ZoroApplication
            private set
    }
}
