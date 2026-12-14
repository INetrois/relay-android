package app.relay.install

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.URI
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import javax.net.ssl.HttpsURLConnection

enum class ApkSource { GITHUB, GITLAB }

data class ApkRequest(
    val source: ApkSource,
    val releaseAssetUrl: String,
    val sha256: String? = null,
    val expectedPackageName: String? = null,
)

enum class InstalledSignerCheck { MATCH, NOT_VISIBLE_OR_ABSENT }

data class PreparedApk(
    val packageName: String,
    val intent: Intent,
    val unknownSourcesSettings: Intent?,
    val signerCheck: InstalledSignerCheck,
    val versionCode: Long,
    val versionName: String?,
    internal val archiveFile: File,
)

class ApkPreparationException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** Invoke only for a release asset explicitly selected by the user. Progress runs on IO. */
class ApkInstaller(context: Context) {
    private val app = context.applicationContext
    private val pm = app.packageManager

    fun unknownSourcesSettings(): Intent? =
        if (Build.VERSION.SDK_INT >= 26 && !pm.canRequestPackageInstalls()) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + app.packageName))
        } else null

    suspend fun prepare(
        request: ApkRequest,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ): PreparedApk = withContext(Dispatchers.IO) {
        val firstUrl = ApkUrls.check(request.source, request.releaseAssetUrl, first = true)
        val digest = request.sha256?.trim()?.lowercase(Locale.ROOT)?.removePrefix("sha256:")?.let {
            if (!it.matches(Regex("[0-9a-f]{64}"))) throw ApkPreparationException("Некоректна контрольна сума SHA-256.")
            ByteArray(32) { i -> it.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }
        val dir = File(app.cacheDir, "relay-apks")
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            throw ApkPreparationException("Не вдалося створити тимчасову папку для APK.")
        }
        val stale = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir.listFiles()?.filter { it.name.startsWith("relay-") && it.name.endsWith(".apk") && it.lastModified() in 1L until stale }
            ?.forEach { it.delete() }
        val apk = try {
            File.createTempFile("relay-", ".apk", dir)
        } catch (e: IOException) {
            throw ApkPreparationException("Не вдалося створити тимчасовий файл APK.", e)
        }
        var ready = false
        try {
            download(request.source, firstUrl, apk, digest, onProgress)
            currentCoroutineContext().ensureActive()
            val archive = readArchive(apk)
            val packageName = archive.packageName.takeUnless { it.isNullOrBlank() }
                ?: throw ApkPreparationException("У файлі APK немає назви пакета.")
            if (request.expectedPackageName != null && request.expectedPackageName != packageName) {
                throw ApkPreparationException("Назва пакета в APK не відповідає програмі.")
            }
            val check = checkSigners(archive, packageName)
            val uri = FileProvider.getUriForFile(app, app.packageName + ".relay.apk", apk)
            @Suppress("DEPRECATION") // Platform confirmation via FileProvider; no silent-install flags.
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, APK_MIME)
                clipData = ClipData.newRawUri("APK", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                putExtra(Intent.EXTRA_RETURN_RESULT, true)
            }
            val handler = systemInstaller(intent)
                ?: throw ApkPreparationException("На пристрої не знайдено системного встановлювача APK.")
            intent.component = handler
            @Suppress("DEPRECATION")
            val versionCode = if (Build.VERSION.SDK_INT >= 28) archive.longVersionCode else archive.versionCode.toLong()
            val prepared = PreparedApk(packageName, intent, unknownSourcesSettings(), check, versionCode, archive.versionName, apk)
            ready = true
            prepared
        } catch (e: ApkPreparationException) {
            throw e
        } catch (e: IOException) {
            throw ApkPreparationException("Не вдалося завантажити або прочитати APK.", e)
        } finally {
            if (!ready) apk.delete()
        }
    }

    @Suppress("DEPRECATION")
    private fun systemInstaller(intent: Intent): ComponentName? =
        pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY)
            .firstOrNull()?.activityInfo?.let { ComponentName(it.packageName, it.name) }

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= 28) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun readArchive(apk: File): PackageInfo {
        val hasManifest = try {
            ZipFile(apk).use { z -> z.getEntry("AndroidManifest.xml")?.let { !it.isDirectory && it.size > 0 } == true }
        } catch (_: IOException) { false }
        if (!hasManifest) throw ApkPreparationException("Завантажений файл не є APK.")
        return pm.getPackageArchiveInfo(apk.absolutePath, signingFlags())
            ?: throw ApkPreparationException("Android не зміг прочитати APK.")
    }

    private data class Signing(val current: Set<String>, val history: Set<String>)

    @Suppress("DEPRECATION")
    private fun PackageInfo.signing(): Signing {
        if (Build.VERSION.SDK_INT >= 28) {
            val info = signingInfo ?: return Signing(emptySet(), emptySet())
            val current = info.apkContentsSigners.orEmpty().map { it.toCharsString() }.toSet()
            val history = if (info.hasMultipleSigners()) current else
                info.signingCertificateHistory.orEmpty().map { it.toCharsString() }.toSet()
            return Signing(current, history + current)
        }
        val current = signatures.orEmpty().map { it.toCharsString() }.toSet()
        return Signing(current, current)
    }

    @Suppress("DEPRECATION")
    private fun checkSigners(archive: PackageInfo, name: String): InstalledSignerCheck {
        val candidate = archive.signing()
        if (candidate.current.isEmpty()) throw ApkPreparationException("Android не зміг прочитати підпис APK.")
        val previous = try { pm.getPackageInfo(name, signingFlags()).signing() }
        catch (_: PackageManager.NameNotFoundException) { return InstalledSignerCheck.NOT_VISIBLE_OR_ABSENT }
        catch (_: SecurityException) { return InstalledSignerCheck.NOT_VISIBLE_OR_ABSENT }
        if (previous.current.isEmpty()) return InstalledSignerCheck.NOT_VISIBLE_OR_ABSENT
        // Single-signer forward rotation can be valid. The installer verifies actual proof/capabilities.
        val compatible = previous.current == candidate.current ||
            (previous.current.size == 1 && candidate.current.size == 1 && previous.current.first() in candidate.history)
        if (!compatible) throw ApkPreparationException("Підпис APK не збігається з підписом встановленої програми.")
        return InstalledSignerCheck.MATCH
    }

    private suspend fun download(
        source: ApkSource,
        initial: URI,
        output: File,
        expected: ByteArray?,
        progress: (Long, Long?) -> Unit,
    ) {
        val job = currentCoroutineContext()
        val deadline = SystemClock.elapsedRealtime() + 5 * 60 * 1000L
        var url = initial
        for (hop in 0..5) {
            job.ensureActive()
            if (SystemClock.elapsedRealtime() >= deadline) throw ApkPreparationException("Час завантаження APK вичерпано.")
            val connection = (url.toURL().openConnection() as HttpsURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 12_000
                readTimeout = 20_000
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "Relay-Android")
            }
            try {
                val status = connection.responseCode
                if (status in REDIRECT_CODES) {
                    if (hop == 5) throw ApkPreparationException("Забагато перенаправлень під час завантаження.")
                    val location = connection.getHeaderField("Location")
                        ?: throw ApkPreparationException("Сервер не надав адресу перенаправлення.")
                    val resolved = try { url.resolve(location).toASCIIString() }
                    catch (_: IllegalArgumentException) { throw ApkPreparationException("Некоректна адреса перенаправлення.") }
                    url = ApkUrls.check(source, resolved, first = false)
                    continue
                }
                if (status != 200) throw ApkPreparationException("Сервер не віддав APK (HTTP $status).")
                if (connection.contentEncoding?.equals("identity", ignoreCase = true) == false) {
                    throw ApkPreparationException("Сервер повернув непідтримуване кодування файлу.")
                }
                val length = connection.contentLengthLong.takeIf { it >= 0 }
                if (length != null && length > MAX_BYTES) throw ApkPreparationException("APK перевищує 256 МіБ.")
                val hash = expected?.let { MessageDigest.getInstance("SHA-256") }
                var written = 0L
                var nextReportAt = 0L
                val buffer = ByteArray(64 * 1024)
                connection.inputStream.use { input ->
                    output.outputStream().buffered().use { file ->
                        while (true) {
                            job.ensureActive()
                            val now = SystemClock.elapsedRealtime()
                            if (now >= deadline) throw ApkPreparationException("Час завантаження APK вичерпано.")
                            val n = input.read(buffer)
                            if (n < 0) break
                            if (n == 0) continue
                            written += n
                            if (written > MAX_BYTES) throw ApkPreparationException("APK перевищує 256 МіБ.")
                            file.write(buffer, 0, n)
                            hash?.update(buffer, 0, n)
                            if (now >= nextReportAt) {
                                progress(written, length)
                                nextReportAt = now + 200
                            }
                        }
                    }
                }
                if (written == 0L || (length != null && written != length)) {
                    throw ApkPreparationException("Розмір завантаженого APK не збігається з очікуваним.")
                }
                if (expected != null && hash != null && !MessageDigest.isEqual(expected, hash.digest())) {
                    throw ApkPreparationException("Контрольна сума APK не збігається з даними релізу.")
                }
                progress(written, length ?: written)
                return
            } finally {
                connection.disconnect()
            }
        }
    }

    private companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
        const val MAX_BYTES = 256L * 1024 * 1024
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

/** Initial and redirect URLs are constrained independently; no arbitrary provider asset URLs. */
internal object ApkUrls {
    private val ghRelease = Regex("/[^/]+/[^/]+/releases/download/.+/[^/]+(?i:\\.apk)")
    private const val PROJECT = "(?:/[^/]+){2,}"
    private const val APK_NAME = "[^/]+(?i:\\.apk)"
    private val glPaths = listOf(
        Regex("$PROJECT/-/releases/[^/]+/downloads/.+"),
        Regex("$PROJECT/-/package_files/[0-9]+/download"),
        Regex("$PROJECT/-/jobs/[0-9]+/artifacts/raw/.+"),
        Regex("(?:$PROJECT)?/-/project/[0-9]+/uploads/[0-9a-fA-F]{32}/$APK_NAME"),
        Regex("$PROJECT/uploads/[0-9a-fA-F]{32}/$APK_NAME"),
        Regex("/api/v4/projects/.+/packages/generic/[^/]+/[^/]+/$APK_NAME"),
        Regex("/api/v4/projects/.+/jobs/[0-9]+/artifacts/.+"),
    )
    private val ghCdn = setOf("release-assets.githubusercontent.com", "objects.githubusercontent.com")

    fun check(source: ApkSource, value: String, first: Boolean): URI {
        if (value.length > 8192) denied()
        val url = try { URI(value) } catch (_: java.net.URISyntaxException) { denied() }
        val host = url.host?.lowercase(Locale.ROOT) ?: denied()
        val path = url.path ?: denied()
        if (!"https".equals(url.scheme, ignoreCase = true) ||
            url.userInfo != null || url.fragment != null || (url.port != -1 && url.port != 443) ||
            path.any { it == '\\' || it.isISOControl() } || path.split('/').any { it == "." || it == ".." }
        ) denied()
        val allowed = when (source) {
            ApkSource.GITHUB -> (host == "github.com" && ghRelease.matches(path) && url.rawQuery == null) ||
                (!first && host in ghCdn && path.startsWith("/github-production-release-asset"))
            ApkSource.GITLAB -> host == "gitlab.com" && glPaths.any { it.matches(path) } && url.rawQuery == null
        }
        if (!allowed) denied()
        return url
    }

    private fun denied(): Nothing = throw ApkPreparationException("Посилання на APK веде за межі підтримуваного джерела релізів.")
}
