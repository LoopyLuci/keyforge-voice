package io.loopyluci.keyforge.update

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Background update worker: checks GitHub releases, downloads the APK with a
 * persistent notification, and installs it when the mode requests it. The final
 * install still goes through the system installer unless the device grants
 * silent install (root/system package installer).
 */
class UpdateService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val ctx = applicationContext
        if (running) return START_NOT_STICKY
        running = true

        val mode = intent?.getStringExtra(EXTRA_MODE)?.let {
            runCatching { UpdateMode.valueOf(it) }.getOrDefault(UpdateMode.MANUAL)
        } ?: UpdatePrefs.mode(ctx)

        UpdateNotifications.ensure(ctx)
        val ni = NotificationCompat.Builder(ctx, "updates")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("KeyForge updates")
            .setContentText("Checking for updates…")
            .setOngoing(true)
            .build()
        startForeground(1, ni)

        scope.launch {
            try {
                val info = UpdateManager.check(ctx)
                if (info == null) {
                    UpdateNotifications.error(ctx, "You are up to date")
                    finish()
                    return@launch
                }
                UpdateNotifications.progress(ctx, "Downloading ${info.versionName}", 0)
                val file = UpdateManager.download(ctx, info) { p ->
                    UpdateNotifications.progress(ctx, "Downloading ${info.versionName}", (p * 100).toInt())
                }
                UpdatePrefs.setDownloadedVersionCode(ctx, info.versionCode)
                UpdatePrefs.setDownloadedApkName(ctx, file.name)
                UpdatePrefs.setLastCheck(ctx, System.currentTimeMillis())

                val canInstall = UpdateActions.canInstall(ctx)
                val installed = mode == UpdateMode.AUTO_INSTALL && canInstall && UpdateActions.install(ctx, file)
                if (mode == UpdateMode.AUTO_INSTALL && !canInstall) {
                    UpdateActions.openUnknownSources(ctx)
                }
                UpdateNotifications.complete(ctx, info, installed)
                if (mode != UpdateMode.MANUAL) finish()
            } catch (e: Exception) {
                UpdateNotifications.error(ctx, e.message ?: "Update failed")
                finish()
            } finally {
                running = false
            }
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        stopForeground(true)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_MODE = "mode"
        const val EXTRA_REPO = "repo"

        fun start(ctx: Context, mode: UpdateMode, repo: String) {
            val i = Intent(ctx, UpdateService::class.java)
                .putExtra(EXTRA_MODE, mode.name)
                .putExtra(EXTRA_REPO, repo)
            ContextCompat.startForegroundService(ctx, i)
        }
    }
}