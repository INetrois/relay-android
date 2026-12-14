package app.relay.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.net.URI
import java.util.Locale
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Sources are exact publisher artwork paths or the usual Android store-metadata filenames. */
internal object RepoIconSources {
    private const val GITHUB_RAW = "https://raw.githubusercontent.com/"
    private const val F_DROID = "https://f-droid.org/repo/"
    private const val FASTLANE = "fastlane/metadata/android/en-US/images/icon.png"

    private data class Published(val catalogPath: String? = null, val repositoryPath: String? = null)

    // These catalog files are the public app icons on the corresponding F-Droid package pages.
    // Never convert a package name discovered on the device into an outgoing icon request.
    private val published = mapOf(
        "localsend/localsend" to Published(
            "org.localsend.localsend_app/en-US/icon_dWMGq3-j8OMRJVh9FIZdNi18jl9qo_z2pjjXR-l_oaI=.png",
            "app/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
        ),
        "antennapod/antennapod" to Published(
            "de.danoeh.antennapod/en-US/icon_w44b41PyuNt3pI7Gh8zYHJrWgu__3HT7YSWZtttfenk=.png",
            "ui/common/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
        ),
        "imranr98/obtainium" to Published(repositoryPath = "assets/graphics/icon-512x512.png"),
        "gsantner/markor" to Published(
            "net.gsantner.markor/en/icon_jm7Yt2QTE4iuxQp_T98o-PSJ4m6GPzmawSrx99KYiE8=.png",
            "app/src/main/res/drawable-xxxhdpi/ic_launcher.png",
        ),
        "neoapplications/neo-store" to Published(
            "com.machiav3lli.fdroid/en-US/icon_MDlGcc6y5jvKKUH6GKQqhJdcbIZBwVXVBElBcoczxDg=.png",
            "metadata/en-US/images/icon.png",
        ),
    )
    private const val FDROID_CLIENT = "org.fdroid.fdroid/en-US/icon_0slNR8J9edqDZDoyWABFZrqQONU9EyiNVwM6B3Jui_Q=.png"

    fun identity(ref: RepoRef) = ref.source.name + ":" +
        if (ref.source == Source.GITHUB) ref.path.lowercase(Locale.ROOT) else ref.path

    fun archiveFilename(ref: RepoRef): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(identity(ref).toByteArray(Charsets.UTF_8))
        return hash.joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') } + ".png"
    }

    fun candidates(ref: RepoRef): List<URI> {
        val key = ref.path.lowercase(Locale.ROOT)
        val canonical = if (ref.source == Source.GITHUB) published[key] else null
        val urls = buildList {
            canonical?.catalogPath?.let { add(F_DROID + it) }
            if (ref.source == Source.GITLAB && key == "fdroid/fdroidclient") add(F_DROID + FDROID_CLIENT)
            when (ref.source) {
                Source.GITHUB -> {
                    val base = GITHUB_RAW + ref.path + "/HEAD/"
                    canonical?.repositoryPath?.let { add(base + it) }
                    add(base + FASTLANE)
                    add(base + "metadata/en-US/images/icon.png")
                }
                Source.GITLAB -> {
                    val base = "https://gitlab.com/" + ref.path + "/-/raw/"
                    add(base + "HEAD/" + FASTLANE)
                    add(base + "main/" + FASTLANE)
                    add(base + "master/" + FASTLANE)
                }
            }
        }
        return urls.distinct().take(4).map(::URI).filter(::safe)
    }

    fun safe(uri: URI): Boolean {
        val path = uri.path ?: return false
        return uri.scheme == "https" && uri.userInfo == null && uri.fragment == null && uri.rawQuery == null &&
            (uri.port == -1 || uri.port == 443) && path.length in 1..1250 &&
            path.none { it == '\\' || it.isISOControl() } &&
            path.split('/').drop(1).none { it.isEmpty() || it == "." || it == ".." } &&
            path.endsWith(".png", ignoreCase = true) &&
            when (uri.host) {
                "f-droid.org" -> path.startsWith("/repo/") && path.substringAfterLast('/').startsWith("icon_")
                "raw.githubusercontent.com" -> path.split('/').size >= 6 && "/HEAD/" in path
                "gitlab.com" -> "/-/raw/" in path
                else -> false
            }
    }

    fun isRaster(data: ByteArray): Boolean {
        if (data.size < 12) return false
        return data[0] == 0x89.toByte() && data[1] == 0x50.toByte() && data[2] == 0x4E.toByte() &&
            data[3] == 0x47.toByte() && data[4] == 13.toByte() && data[5] == 10.toByte() &&
            data[6] == 26.toByte() && data[7] == 10.toByte() ||
            data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() && data[2] == 0xFF.toByte() ||
            data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() &&
            data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte() &&
            data[8] == 'W'.code.toByte() && data[9] == 'E'.code.toByte() &&
            data[10] == 'B'.code.toByte() && data[11] == 'P'.code.toByte()
    }
}

/** Lazy icons. List rendering never downloads an APK or enumerates installed packages. */
internal object RepoIcons {
    private const val MAX_BYTES = 384 * 1024
    private const val MAX_SIDE = 2048
    private const val ICON_SIDE = 256
    private const val CACHE_BYTES = 6 * 1024 * 1024
    private const val MISS_TTL = 15 * 60 * 1_000L
    private const val RETRY_TTL = 90_000L
    private const val LOOKUP_TIMEOUT = 6_000L
    private val parallel = Semaphore(4)
    private val lanes = Array(23) { Mutex() }
    private val positive = object : LruCache<String, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val missing = LruCache<String, Long>(160)
    private val archiveWrites = Mutex()
    private val changes = ArchiveIconUpdates()
    fun archiveChanges(ref: RepoRef): Flow<Long> = changes.observe(archiveKey(ref))

    /** A local fallback from the already-validated APK; never affects installation success. */
    @Suppress("DEPRECATION")
    suspend fun rememberDownloaded(context: Context, ref: RepoRef, apk: File, expectedPackage: String) =
        withContext(Dispatchers.IO) {
            try {
                val app = context.applicationContext
                // Only the private archive handed back by the verified download flow.
                val downloads = File(app.cacheDir, "relay-apks").canonicalFile
                val archive = apk.canonicalFile
                if (archive.parentFile != downloads || !archive.isFile || !archive.name.endsWith(".apk")) return@withContext
                if (positive.get(remoteKey(ref)) != null) return@withContext

                val pm = app.packageManager
                val info = pm.getPackageArchiveInfo(archive.path, 0) ?: return@withContext
                if (info.packageName != expectedPackage) return@withContext
                val application = info.applicationInfo ?: return@withContext
                if (application.icon == 0) return@withContext
                application.sourceDir = archive.path
                application.publicSourceDir = archive.path
                val drawable = application.loadIcon(pm)
                if (drawable.constantState != null &&
                    drawable.constantState == pm.defaultActivityIcon.constantState) return@withContext
                val bitmap = drawable.toBitmap(ICON_SIDE, ICON_SIDE, Bitmap.Config.ARGB_8888)
                currentCoroutineContext().ensureActive()
                archiveWrites.withLock {
                    val target = archiveIconFile(app, ref)
                    val dir = target.parentFile ?: return@withLock
                    if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return@withLock
                    val tmp = File.createTempFile("relay-icon-", ".tmp", dir)
                    try {
                        val saved = tmp.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                        if (!saved || tmp.length() !in 1L..MAX_BYTES.toLong()) return@withLock
                        Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        positive.put(archiveKey(ref), bitmap)
                        changes.changed(archiveKey(ref))
                        dir.listFiles()?.asSequence()?.filter { CACHED_ICON_NAME.matches(it.name) }
                            ?.sortedByDescending { it.lastModified() }?.drop(60)?.forEach { it.delete() }
                    } finally {
                        tmp.delete()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                // Artwork failure never interrupts an explicitly requested installation.
            } catch (_: RuntimeException) {
                // Missing or malformed resources are optional artwork.
            } catch (_: OutOfMemoryError) {
                // A malformed or unusually large icon should not fail the download.
            }
        }

    private val CACHED_ICON_NAME = Regex("[0-9a-f]{64}\\.png")
    private fun remoteKey(ref: RepoRef) = "repo:" + RepoIconSources.identity(ref)
    private fun archiveKey(ref: RepoRef) = "apk:" + RepoIconSources.identity(ref)

    private fun archiveIconFile(context: Context, ref: RepoRef): File =
        File(File(context.cacheDir, "relay-archive-icons"), RepoIconSources.archiveFilename(ref))

    private fun cachedArchive(context: Context, ref: RepoRef): Bitmap? {
        val key = archiveKey(ref)
        positive.get(key)?.let { return it }
        return runCatching {
            val file = archiveIconFile(context, ref)
            if (file.isFile && file.length() in 1L..MAX_BYTES.toLong())
                BitmapFactory.decodeFile(file.path)?.also { positive.put(key, it) }
            else null
        }.getOrNull()
    }


    suspend fun load(context: Context, ref: RepoRef, packageName: String?): Bitmap? =
        withContext(Dispatchers.IO) {
            installed(context.applicationContext, packageName)?.let { return@withContext it }
            val repoKey = remoteKey(ref)
            positive.get(repoKey)?.let { return@withContext it }
            cachedArchive(context, ref)?.let { return@withContext it }
            if (missStillFresh(repoKey)) return@withContext null
            val lane = lanes[(repoKey.hashCode() and Int.MAX_VALUE) % lanes.size]
            lane.withLock {
                positive.get(repoKey)?.let { return@withLock it }
                if (missStillFresh(repoKey)) return@withLock null
                parallel.withPermit {
                    val deadline = SystemClock.elapsedRealtime() + LOOKUP_TIMEOUT
                    var temporaryFailure = false
                    for (url in RepoIconSources.candidates(ref)) {
                        currentCoroutineContext().ensureActive()
                        if (SystemClock.elapsedRealtime() >= deadline) {
                            temporaryFailure = true
                            break
                        }
                        val icon = try { fetch(url, deadline) } catch (e: CancellationException) { throw e }
                        catch (_: IOException) { temporaryFailure = true; null }
                        catch (_: IllegalArgumentException) { null }
                        if (icon != null) {
                            positive.put(repoKey, icon)
                            return@withPermit icon
                        }
                    }
                    missing.put(repoKey, SystemClock.elapsedRealtime() +
                        if (temporaryFailure) RETRY_TTL else MISS_TTL)
                    null
                }
            }
        }

    private fun missStillFresh(key: String): Boolean =
        missing.get(key)?.let { it > SystemClock.elapsedRealtime() } == true

    @Suppress("DEPRECATION")
    private fun installed(context: Context, id: String?): Bitmap? {
        if (id.isNullOrBlank() || id.length > 255 ||
            !id.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+"))) return null
        return try {
            val pm = context.packageManager
            // Targeted lookup only. The OS may withhold apps outside its visibility rules.
            val pkg = pm.getPackageInfo(id, 0)
            if ((pkg.applicationInfo?.icon ?: 0) == 0) return null
            val key = "installed:" + id + ":" + pkg.lastUpdateTime
            positive.get(key) ?: pm.getApplicationIcon(id).toBitmap(ICON_SIDE, ICON_SIDE, Bitmap.Config.ARGB_8888)
                .also { positive.put(key, it) }
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            null
        } catch (_: RuntimeException) {
            null
        }
    }

    private suspend fun fetch(url: URI, deadline: Long): Bitmap? {
        if (!RepoIconSources.safe(url)) return null
        val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1).toInt()
        val network = (url.toURL().openConnection() as HttpsURLConnection).apply {
            // External redirects can turn even a trusted repo file URL into a tracking or SSRF URL.
            instanceFollowRedirects = false
            connectTimeout = minOf(remaining, 2_500)
            readTimeout = minOf(remaining, 2_500)
            useCaches = false
            setRequestProperty("User-Agent", "Relay-Android")
            setRequestProperty("Accept", "image/png,image/webp,image/jpeg,application/octet-stream")
            setRequestProperty("Accept-Encoding", "identity")
        }
        try {
            val status = network.responseCode
            if (status == 429 || status in 500..599) throw IOException("Artwork host unavailable.")
            if (status != 200 || network.contentEncoding?.equals("identity", true) == false ||
                network.contentLengthLong > MAX_BYTES) return null
            val length = network.contentLengthLong
            val context = currentCoroutineContext()
            val out = ByteArrayOutputStream(if (length in 1L..MAX_BYTES.toLong()) length.toInt() else 4096)
            network.inputStream.use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    context.ensureActive()
                    if (SystemClock.elapsedRealtime() > deadline) throw IOException("Artwork timeout.")
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (out.size() + n > MAX_BYTES) return null
                    out.write(buffer, 0, n)
                }
            }
            if (length >= 0L && length != out.size().toLong()) return null
            return decode(out.toByteArray())
        } finally {
            network.disconnect()
        }
    }

    private fun decode(data: ByteArray): Bitmap? {
        if (!RepoIconSources.isRaster(data)) return null
        val info = BitmapFactory.Options().also { it.inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, info)
        if (info.outWidth !in 1..MAX_SIDE || info.outHeight !in 1..MAX_SIDE) return null
        var factor = 1
        while (maxOf(info.outWidth, info.outHeight) / factor > ICON_SIDE * 2) factor *= 2
        val opts = BitmapFactory.Options().also { it.inSampleSize = factor; it.inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeByteArray(data, 0, data.size, opts) ?: return null
        val longest = maxOf(bitmap.width, bitmap.height)
        // Keep a crisp detail image without retaining up to 512×512 for each search result.
        val displaySide = 288
        if (longest <= displaySide) return bitmap
        val fit = Bitmap.createScaledBitmap(bitmap,
            (bitmap.width * displaySide / longest).coerceAtLeast(1),
            (bitmap.height * displaySide / longest).coerceAtLeast(1), true)
        if (fit !== bitmap) bitmap.recycle()
        return fit
    }
}


/** Coalesce icon updates per repo so unrelated visible rows don't restart loading. */
internal class ArchiveIconUpdates(private val maxKeys: Int = 96) {
    private val revisions = MutableStateFlow<Map<String, Long>>(emptyMap())
    private val sequence = java.util.concurrent.atomic.AtomicLong()
    init { require(maxKeys > 0) }

    fun observe(key: String): Flow<Long> = revisions.map { it[key] ?: 0L }.distinctUntilChanged()

    fun changed(key: String) {
        val revision = sequence.incrementAndGet()
        revisions.update { previous ->
            if ((previous[key] ?: 0L) >= revision) previous
            else LinkedHashMap(previous).apply {
                remove(key)
                this[key] = revision
                while (size > maxKeys) remove(keys.first())
            }
        }
    }
}
