package io.loopyluci.keyforge.update

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

enum class UpdateMode { MANUAL, AUTO_DOWNLOAD, AUTO_INSTALL }

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val apkName: String,
    val notes: String,
)

object UpdatePrefs {
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("keyforge_updates", Context.MODE_PRIVATE)

    fun mode(context: Context): UpdateMode =
        runCatching { UpdateMode.valueOf(prefs(context).getString("mode", "MANUAL") ?: "MANUAL") }
            .getOrDefault(UpdateMode.MANUAL)

    fun setMode(context: Context, mode: UpdateMode) =
        prefs(context).edit().putString("mode", mode.name).apply()

    fun lastCheck(context: Context): Long = prefs(context).getLong("lastCheck", 0L)
    fun setLastCheck(context: Context, value: Long) = prefs(context).edit().putLong("lastCheck", value).apply()

    fun downloadedVersionCode(context: Context): Int = prefs(context).getInt("downloadedVersionCode", 0)
    fun setDownloadedVersionCode(context: Context, value: Int) = prefs(context).edit().putInt("downloadedVersionCode", value).apply()

    fun downloadedApkName(context: Context): String? = prefs(context).getString("downloadedApkName", null)
    fun setDownloadedApkName(context: Context, name: String?) = prefs(context).edit().putString("downloadedApkName", name).apply()
}

object UpdateManager {
    const val REPO_OWNER = "LoopyLuci"
    private var repoName = "keyforge-keyboard"

    fun init(context: Context, repo: String) {
        repoName = repo
    }

    private fun apiUrl(repo: String = repoName): String =
        "https://api.github.com/repos/$REPO_OWNER/$repo/releases/latest"

    suspend fun check(context: Context): UpdateInfo? = check(context, repoName)

    suspend fun check(context: Context, repo: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val current = currentVersionCode(context)
        try {
            val conn = java.net.URL(apiUrl(repo)).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "KeyForge-Update")
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            if (conn.responseCode != 200) return@withContext null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val assets = json.optJSONArray("assets") ?: return@withContext null
            val apk = (0 until assets.length())
                .map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
                ?: return@withContext null
            val tag = json.optString("tag_name", "").removePrefix("v")
            val parsedCode = parseVersionCode(tag, json.optString("name", ""), apk.optString("name", ""))
            if (parsedCode <= current) return@withContext null
            UpdateInfo(
                versionCode = parsedCode,
                versionName = json.optString("name", tag).ifBlank { tag },
                apkUrl = apk.optString("browser_download_url"),
                apkName = apk.optString("name", "update.apk"),
                notes = json.optString("body", ""),
            )
        } catch (e: Exception) {
            null
        }
    }

    /** Maps v1.2.3 / release name digits to a monotonic versionCode. */
    internal fun parseVersionCode(vararg parts: String): Int {
        val text = parts.joinToString(" ")
        val nums = Regex("\\d+(?:\\.\\d+)*").find(text)?.value?.split('.')?.mapNotNull { it.toIntOrNull() } ?: return 0
        return nums.fold(1) { acc, p -> acc * 1000 + p }
    }

    fun currentVersionCode(context: Context): Int = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).versionCode
    } catch (e: Exception) { 0 }

    fun currentVersionName(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
    } catch (e: Exception) { "0" }

    fun apkFile(context: Context, info: UpdateInfo): File {
        val dir = context.getExternalFilesDir(null) ?: context.filesDir
        return File(dir, info.apkName)
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val target = apkFile(context, info)
            val conn = java.net.URL(info.apkUrl).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 20000
            conn.readTimeout = 120000
            conn.connect()
            val total = conn.contentLengthLong
            val input = conn.inputStream
            val output = FileOutputStream(target)
            val buffer = ByteArray(64 * 1024)
            var done = 0L
            input.use { i -> output.use { o ->
                while (true) {
                    val read = i.read(buffer)
                    if (read == -1) break
                    o.write(buffer, 0, read)
                    done += read
                    if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                }
            } }
            target
        }
}