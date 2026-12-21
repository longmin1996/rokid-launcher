package vn.minlab.rokidlauncher.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ReleaseInfo(
    val tagName: String,
    val assetName: String,
    val downloadUrl: String,
    val isNewer: Boolean
)

object AppUpdateManager {

    suspend fun checkLatestRelease(repoSlug: String, currentVersion: String): Result<ReleaseInfo> =
        withContext(Dispatchers.IO) {
            runCatching {
                val slug = repoSlug.trim().removePrefix("https://github.com/").trim('/')
                require(slug.contains("/")) { "Tên repo không hợp lệ (dạng user/repo)." }
                val conn = (URL("https://api.github.com/repos/$slug/releases/latest").openConnection()
                    as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "RokidLauncher-RV101")
                }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                conn.disconnect()
                if (code !in 200..299) {
                    error("Không kiểm tra được (HTTP $code). Hãy kiểm tra mạng hoặc tên repo.")
                }

                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim()
                val assets = json.optJSONArray("assets")
                var apkName = ""
                var apkUrl = ""
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val a = assets.getJSONObject(i)
                        val name = a.optString("name", "")
                        if (name.endsWith(".apk", ignoreCase = true)) {
                            apkName = name
                            apkUrl = a.optString("browser_download_url", "")
                            break
                        }
                    }
                }
                if (apkUrl.isBlank()) error("Bản phát hành $tag chưa có tệp APK.")
                ReleaseInfo(
                    tagName = tag,
                    assetName = apkName,
                    downloadUrl = apkUrl,
                    isNewer = compareVersions(tag.removePrefix("v").removePrefix("V"), currentVersion) > 0
                )
            }
        }

    suspend fun downloadAndInstall(context: Context, release: ReleaseInfo): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(context.cacheDir, "updates").apply { mkdirs() }
                val outFile = File(dir, release.assetName.ifBlank { "RokidLauncher-update.apk" })
                val conn = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 20000
                    instanceFollowRedirects = true
                }
                if (conn.responseCode !in 200..299) {
                    conn.disconnect()
                    error("Tải APK lỗi (HTTP ${conn.responseCode}).")
                }
                conn.inputStream.use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output)
                    }
                }
                conn.disconnect()
                outFile
            }
        }

    fun launchInstaller(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(permIntent)
            return
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
