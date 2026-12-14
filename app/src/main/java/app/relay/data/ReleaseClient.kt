package app.relay.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class Source(val host: String, val apiHost: String) {
    GITHUB("github.com", "api.github.com"),
    GITLAB("gitlab.com", "gitlab.com")
}

data class RepoRef(val source: Source, val path: String) {
    init { require(validPath(source, path)) { "Некоректний шлях репозиторію" } }
    val webUrl: String get() = "https://${source.host}/$path"
}

data class Repo(val ref: RepoRef, val name: String, val description: String, val stars: Int)

data class ApkAsset(
    val name: String,
    val url: String,
    val size: Long? = null,
    val sha256: String? = null
)

data class AppRelease(
    val tag: String,
    val title: String,
    val notes: String,
    val publishedAt: String?,
    val webUrl: String,
    val assets: List<ApkAsset>,
    val prerelease: Boolean = false
)

class RepoApiException(
    val source: Source,
    val status: Int?,
    val retryAtMillis: Long? = null,
    message: String,
    cause: Throwable? = null
) : IOException(message, cause) {
    val isRateLimited: Boolean get() = status == 429 || retryAtMillis != null && status == 403
}

class ReleaseClient internal constructor(private val get: (Source, String) -> String) {
    constructor() : this(::request)

    suspend fun search(query: String, source: Source, limit: Int = 20): List<Repo> =
        withContext(Dispatchers.IO) {
            val raw = query.trim().take(160)
            if (raw.isEmpty()) return@withContext emptyList()
            val max = limit.coerceIn(1, 50)
            val url = when (source) {
                Source.GITHUB -> "https://api.github.com/search/repositories?q=${encode(raw)}&per_page=$max"
                Source.GITLAB -> "https://gitlab.com/api/v4/projects?search=${encode(raw)}&visibility=public&order_by=star_count&sort=desc&per_page=$max"
            }
            decoded(source) {
                val body = get(source, url)
                val entries = if (source == Source.GITHUB) JSONObject(body).getJSONArray("items") else JSONArray(body)
                entries.objects().mapNotNull { parseRepo(source, it) }.distinctBy { it.ref }.take(max).toList()
            }
        }

    suspend fun repository(ref: RepoRef): Repo = withContext(Dispatchers.IO) {
        decoded(ref.source) {
            parseRepo(ref.source, JSONObject(get(ref.source, repoApi(ref))))
                ?: throw JSONException("Missing repository path")
        }
    }

    suspend fun latestRelease(
        ref: RepoRef,
        supportedAbis: List<String>,
        includePrerelease: Boolean = false
    ): AppRelease? = withContext(Dispatchers.IO) {
        decoded(ref.source) {
            // GitHub's API has no server-side asset filename/ABI filter. GitLab release links
            // likewise require selection on the client. Bound fallback to avoid exhausting API limits.
            for (page in 1..3) {
                val body = get(ref.source, "${repoApi(ref)}/releases?per_page=20&page=$page")
                val releases = JSONArray(body)
                val usable = releases.objects().mapNotNull { parseRelease(ref, it, supportedAbis) }
                    .filter { !it.prerelease || includePrerelease }
                    .sortedByDescending { parseDate(it.publishedAt) ?: Instant.MIN }
                    .firstOrNull()
                if (usable != null) return@decoded usable
                if (releases.length() < 20) return@decoded null
            }
            null
        }
    }

    fun parseRepoUrl(value: String): RepoRef? {
        val raw = value.trim()
        val uri = httpsUri(if (raw.startsWith("github.com/", true) ||
            raw.startsWith("gitlab.com/", true)) "https://$raw" else raw) ?: return null
        val source = Source.entries.firstOrNull { it.host.equals(uri.host, true) } ?: return null
        val segments = uri.path.trim('/').split('/')
        val parts = when (source) {
            Source.GITHUB -> segments.take(2)
            Source.GITLAB -> segments.takeWhile { it != "-" }
        }.toMutableList()
        if (parts.size < 2) return null
        parts[parts.lastIndex] = parts.last().removeSuffix(".git")
        val path = parts.joinToString("/")
        return if (validPath(source, path)) RepoRef(source, path) else null
    }
}

private fun repoApi(ref: RepoRef): String = when (ref.source) {
    Source.GITHUB -> "https://api.github.com/repos/${ref.path}"
    Source.GITLAB -> "https://gitlab.com/api/v4/projects/${encode(ref.path)}"
}

private fun validPath(source: Source, path: String): Boolean {
    val parts = path.split('/')
    return parts.size >= 2 && (source != Source.GITHUB || parts.size == 2) &&
        parts.all { it.matches(Regex("[A-Za-z0-9_.-]{1,255}")) && it !in setOf(".", "..", "-") }
}

private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

private fun JSONArray.objects(): Sequence<JSONObject> =
    (0 until length()).asSequence().mapNotNull { optJSONObject(it) }

private fun JSONObject.string(key: String): String = if (isNull(key)) "" else optString(key, "")

private fun parseRepo(source: Source, data: JSONObject): Repo? {
    if (data.optBoolean("private", false) || data.string("visibility") == "private") return null
    val path = data.string(if (source == Source.GITHUB) "full_name" else "path_with_namespace")
    if (!validPath(source, path)) return null
    return Repo(
        ref = RepoRef(source, path),
        name = data.string("name").ifBlank { path.substringAfterLast('/') },
        description = data.string("description").take(1600),
        stars = data.optInt(if (source == Source.GITHUB) "stargazers_count" else "star_count").coerceAtLeast(0)
    )
}

private fun parseRelease(ref: RepoRef, release: JSONObject, abis: List<String>): AppRelease? {
    val gh = ref.source == Source.GITHUB
    val tag = release.string("tag_name")
    if (tag.isBlank() || release.optBoolean("draft", false) || release.optBoolean("upcoming_release", false)) return null
    val date = release.string(if (gh) "published_at" else "released_at").ifBlank {
        release.string("created_at")
    }.ifBlank { null }
    if (!gh && parseDate(date)?.isAfter(Instant.now()) == true) return null
    // GitLab does not expose the GitHub prerelease flag. Infer common suffixes only there.
    val prerelease = if (gh) release.optBoolean("prerelease", false) else PRERELEASE.containsMatchIn(tag)
    val links = if (gh) release.optJSONArray("assets") else release.optJSONObject("assets")?.optJSONArray("links")
    val assets = links?.objects()?.mapNotNull { parseAsset(ref, it) }?.mapNotNull { asset ->
        assetRank(asset.name, abis)?.let { rank -> rank to asset }
    }?.sortedBy { it.first }?.map { it.second }?.distinctBy { it.url }?.toList().orEmpty()
    if (assets.isEmpty()) return null
    val url = (if (gh) release.string("html_url") else release.optJSONObject("_links")?.string("self").orEmpty())
    val webUrl = httpsUri(url)?.takeIf { it.host.equals(ref.source.host, true) }?.toASCIIString()
        ?: if (gh) "${ref.webUrl}/releases/tag/${encode(tag)}" else "${ref.webUrl}/-/releases/${encode(tag)}"
    return AppRelease(tag, release.string("name").ifBlank { tag },
        release.string(if (gh) "body" else "description").take(16_000),
        date, webUrl, assets, prerelease)
}

private val PRERELEASE = Regex("""(?i)(?:^|[-._])(alpha|beta|preview|nightly|canary|dev|rc|snapshot)(?:[0-9]|$|[-._])""")
private val SHA256 = Regex("""(?i)sha256:([0-9a-f]{64})""")
private val SPLIT_NAME = Regex("""(?i)^(split_config|config|split)[._-].*\.apk$""")
private val ABI_PATTERNS = listOf(
    "arm64-v8a" to "arm64[-_]?v8a|arm64|aarch64",
    "armeabi-v7a" to "armeabi[-_]?v7a|armv7a?|armhf",
    "x86_64" to "x86[-_]?64|x64|amd64",
    "x86" to "x86(?![-_]?64)|i[3-6]86"
).map { (abi, pattern) -> abi to Regex("(?i)(?:^|[^a-z0-9])(?:$pattern)(?=$|[^a-z0-9])") }

private fun assetRank(name: String, abis: List<String>): Int? {
    val named = ABI_PATTERNS.filter { it.second.containsMatchIn(name) }.map { it.first }.toSet()
    if (named.isEmpty()) return if (name.contains("universal", true)) 40 else 50
    if (abis.isEmpty()) return 60
    return abis.indexOfFirst { it.lowercase() in named }.takeIf { it >= 0 }
}

private fun parseAsset(ref: RepoRef, json: JSONObject): ApkAsset? {
    val source = ref.source
    if (source == Source.GITHUB && json.string("state").let { it.isNotEmpty() && it != "uploaded" }) return null
    val options = if (source == Source.GITHUB) listOf(json.string("browser_download_url")) else
        listOf(json.string("direct_asset_url"), json.string("url"))
    for (option in options) {
        val uri = httpsUri(option) ?: continue
        if (!uri.host.equals(source.host, true) || !validAssetPath(ref, uri.path)) continue
        val filename = sequenceOf(uri.path.substringAfterLast('/'), json.string("name"))
            .firstOrNull { it.endsWith(".apk", ignoreCase = true) && it.none { c -> c == '/' || c == '\\' || c.isISOControl() } }
            ?: continue
        if (SPLIT_NAME.matches(filename)) continue
        return ApkAsset(filename, uri.toASCIIString(), json.optLong("size", -1).takeIf { it >= 0 },
            if (source == Source.GITHUB) SHA256.matchEntire(json.string("digest"))?.groupValues?.get(1)?.lowercase() else null)
    }
    return null
}

private val GH_DOWNLOAD = Regex("""^/releases/download/[^/]+/[^/]+\.apk$""", RegexOption.IGNORE_CASE)
private val GL_DOWNLOAD = Regex("""^/(?:-/releases/(?!permalink/)[^/]+/downloads/.+|-/package_files/\d+/download|-/jobs/\d+/artifacts/raw/.+|(?:-/project/\d+/)?uploads/[a-fA-F0-9]{32}/[^/]+\.apk)$""")
private val GL_GENERIC = Regex("""^/api/v4/projects/.+/packages/generic/[^/]+/[^/]+/[^/]+\.apk$""")

private fun validAssetPath(ref: RepoRef, path: String): Boolean {
    val relative = path.drop(ref.path.length + 1)
    val sameProject = path.startsWith("/${ref.path}/", ignoreCase = ref.source == Source.GITHUB)
    return when (ref.source) {
        Source.GITHUB -> sameProject && GH_DOWNLOAD.matches(relative)
        Source.GITLAB -> sameProject && GL_DOWNLOAD.matches(relative) || GL_GENERIC.matches(path)
    }
}

private fun httpsUri(value: String): URI? = runCatching { URI(value) }.getOrNull()?.takeIf {
    it.scheme.equals("https", true) && it.host != null && it.userInfo == null &&
        (it.port == -1 || it.port == 443) && it.path != null &&
        !it.path.contains('\\') && it.path.split('/').none { part -> part == ".." || part == "." }
}

private fun parseDate(value: String?): Instant? =
    value?.let { runCatching { Instant.parse(it) }.getOrNull() }

private inline fun <T> decoded(source: Source, parse: () -> T): T {
    try { return parse() }
    catch (e: RepoApiException) { throw e }
    catch (e: JSONException) { throw RepoApiException(source, null, message = "Не вдалося прочитати відповідь каталогу.", cause = e) }
    catch (e: IOException) { throw RepoApiException(source, null, message = "Не вдалося з’єднатися з каталогом.", cause = e) }
}

private fun request(source: Source, address: String): String {
    var next = address
    for (attempt in 0..5) {
        val target = httpsUri(next)?.takeIf { it.host.equals(source.apiHost, true) }
            ?: throw RepoApiException(source, null, message = "Непідтримуване перенаправлення каталогу.")
        val connection = target.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.requestMethod = "GET"
            connection.setRequestProperty("User-Agent", "Relay-Android/1")
            connection.setRequestProperty("Accept", if (source == Source.GITHUB) "application/vnd.github+json" else "application/json")
            val status = connection.responseCode
            if (status in setOf(301, 302, 303, 307, 308)) {
                val location = connection.getHeaderField("Location")
                    ?: throw RepoApiException(source, status, message = "У перенаправленні каталогу немає адреси.")
                next = runCatching { target.resolve(location).toASCIIString() }.getOrElse {
                    throw RepoApiException(source, status, message = "Некоректне перенаправлення каталогу.", cause = it)
                }
                continue
            }
            if (status !in 200..299) {
                val retry = retryAt(connection, status)
                val message = when {
                    status == 429 || retry != null && status == 403 -> "Ліміт запитів каталогу. Спробуй пізніше."
                    status == 404 -> "Репозиторій не знайдено або він приватний."
                    status == 403 || status == 401 -> "Каталог відмовив у доступі."
                    status == 422 || status == 400 -> "Каталог не прийняв запит."
                    status >= 500 -> "Каталог тимчасово недоступний."
                    else -> "Каталог повернув помилку HTTP $status."
                }
                throw RepoApiException(source, status, retry, message)
            }
            return connection.inputStream.use { stream ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    if (output.size() + count > 8 * 1024 * 1024) {
                        throw RepoApiException(source, status, message = "Відповідь каталогу завелика.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
        } finally { connection.disconnect() }
    }
    throw RepoApiException(source, null, message = "Забагато перенаправлень каталогу.")
}

private fun retryAt(connection: HttpURLConnection, status: Int): Long? {
    val value = connection.getHeaderField("Retry-After")
    if (value != null) {
        value.toLongOrNull()?.takeIf { it in 0..604800 }?.let { return System.currentTimeMillis() + it * 1000 }
        runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }
            .getOrNull()?.let { return it }
    }
    if (status == 429 || status == 403 && connection.getHeaderField("X-RateLimit-Remaining") == "0") {
        return connection.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
            ?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
            ?: System.currentTimeMillis() + 60_000
    }
    return null
}
