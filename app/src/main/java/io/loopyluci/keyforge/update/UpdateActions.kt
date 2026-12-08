package io.loopyluci.keyforge.update

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object UpdateNotifications {
    private const val CHANNEL = "updates"
    private const val PROGRESS_ID = 1001
    private const val DONE_ID = 1002

    fun ensure(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    fun progress(context: Context, text: String, pct: Int) {
        ensure(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("KeyForge update")
            .setContentText(text)
            .setProgress(100, pct, false)
            .setOngoing(true)
            .build()
        nm.notify(PROGRESS_ID, n)
    }

    fun complete(context: Context, info: UpdateInfo, installed: Boolean) {
        ensure(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setClassName(context.packageName, "${context.packageName}.MainActivity")
        val pi = PendingIntent.getActivity(
            context, 0, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(if (installed) "Update installed" else "Download complete")
            .setContentText("KeyForge ${info.versionName} ready" + if (installed) "" else " — tap to install")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        nm.notify(DONE_ID, n)
        nm.cancel(PROGRESS_ID)
    }

    fun error(context: Context, text: String) {
        ensure(context)
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(DONE_ID, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("Update failed")
            .setContentText(text)
            .setAutoCancel(true)
            .build())
    }
}

object UpdateActions {
    /** Returns true if the installer could be launched. Silent install requires
     *  the app to hold INSTALL_PACKAGES (system/root); on a normal device this
     *  falls back to the system install prompt. */
    fun install(context: Context, apk: File): Boolean {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(flags)
        }
        val installIntent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(flags)
        }
        return try {
            if (context.packageManager.queryIntentActivities(viewIntent, 0).isNotEmpty()) {
                context.startActivity(viewIntent); true
            } else if (context.packageManager.queryIntentActivities(installIntent, 0).isNotEmpty()) {
                context.startActivity(installIntent); true
            } else false
        } catch (e: Exception) { false }
    }

    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun openUnknownSources(context: Context) {
        val intent = Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"))
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    fun shareApk(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/vnd.android.package-archive"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share KeyForge APK"))
    }

    /** Share the currently installed APK (for the user to move/backup). */
    fun shareInstalledApk(context: Context) {
        val source = try {
            context.packageManager.getPackageInfo(context.packageName, 0).applicationInfo?.sourceDir
        } catch (e: Exception) { null }
        val apk = source?.let { File(it) }
        if (apk != null && apk.exists()) shareApk(context, apk)
    }
}