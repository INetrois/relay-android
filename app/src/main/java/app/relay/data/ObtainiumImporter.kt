package app.relay.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Locale
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener

data class ImportedApp(
    val ref: RepoRef,
    val name: String?,
    val includePrerelease: Boolean = false
)

data class ImportResult(
    val apps: List<ImportedApp>,
    val skipped: Int,
    val duplicates: Int
)

class ImportFormatException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Import repository references from an Obtainium backup. No network, credentials,
 * stored APK URLs, install claims, or executable settings are read into the result.
 */
class ObtainiumImporter(private val releases: ReleaseClient = ReleaseClient()) {
    /** The caller owns and closes [input]. Call from an I/O dispatcher. */
    fun read(input: InputStream): ImportResult {
        val content = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count == 0) {
                val one = input.read()
                if (one < 0) break
                if (content.size() == MAX_BYTES) throw tooLarge()
                content.write(one)
                continue
            }
            if (content.size() > MAX_BYTES - count) throw tooLarge()
            content.write(buffer, 0, count)
        }
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(content.toByteArray())).toString()
        } catch (e: CharacterCodingException) {
            throw ImportFormatException("Файл Obtainium має бути в кодуванні UTF-8.", e)
        }
        return parse(text)
    }

    fun parse(json: String): ImportResult {
        if (json.length > MAX_BYTES || json.toByteArray(Charsets.UTF_8).size > MAX_BYTES) throw tooLarge()
        val apps = try {
            when (val root = parseValue(json.removePrefix("\uFEFF"))) {
                is JSONArray -> root
                is JSONObject -> root.optJSONArray("apps")
                    ?: throw ImportFormatException("У файлі Obtainium немає списку apps.")
                else -> throw ImportFormatException("Файл Obtainium має містити список застосунків.")
            }
        } catch (e: JSONException) {
            throw ImportFormatException("Не вдалося прочитати JSON Obtainium.", e)
        }
        if (apps.length() > MAX_ITEMS) throw ImportFormatException("У файлі понад $MAX_ITEMS записів. Розділи резервну копію.")
        val imported = mutableListOf<ImportedApp>()
        val seen = mutableSetOf<String>()
        var skipped = 0
        var duplicates = 0
        for (index in 0 until apps.length()) {
            val row = apps.optJSONObject(index)?.let(::parseApp)
            if (row == null) {
                skipped++
                continue
            }
            val path = if (row.ref.source == Source.GITHUB) row.ref.path.lowercase(Locale.ROOT) else row.ref.path
            val key = "${row.ref.source.name}:$path"
            if (seen.add(key)) imported.add(row) else duplicates++
        }
        return ImportResult(imported.toList(), skipped, duplicates)
    }

    private fun parseApp(app: JSONObject): ImportedApp? {
        val url = (app.opt("url") as? String)?.takeIf { it.length in 1..MAX_URL_LENGTH } ?: return null
        val ref = releases.parseRepoUrl(url) ?: return null
        // Keep unsupported source overrides, disabled records and track-only profiles out
        // rather than reinterpreting them as installable GitHub/GitLab apps.
        val override = (app.opt("overrideSource") as? String)?.trim().orEmpty()
        if (override.isNotBlank() && !override.equals(ref.source.name, ignoreCase = true)) return null
        if (app.optBoolean("disabled", false) || app.optBoolean("trackOnly", false)) return null
        val settings = when (val value = app.opt("additionalSettings")) {
            null, JSONObject.NULL -> null
            is JSONObject -> value
            is String -> if (value.isBlank()) null else try {
                parseValue(value) as? JSONObject ?: return null
            } catch (_: JSONException) {
                return null
            }
            else -> return null
        }
        if (settings?.optBoolean("trackOnly", false) == true || settings?.optBoolean("includeDrafts", false) == true) return null
        if (settings != null && UNSUPPORTED_FILTERS.any { key ->
                (settings.opt(key) as? String)?.isNotBlank() == true
            }) return null
        val name = (app.opt("name") as? String)
            ?.take(500)
            ?.filterNot { it.isISOControl() || Character.getType(it) == Character.FORMAT.toInt() }
            ?.trim()
            ?.take(96)
            ?.takeIf { it.isNotBlank() }
        return ImportedApp(ref, name, settings?.optBoolean("includePrereleases", false) == true)
    }

    private fun parseValue(text: String): Any? {
        guardDepth(text)
        val parser = JSONTokener(text)
        val value = parser.nextValue()
        if (parser.nextClean() != '\u0000') throw JSONException("Unexpected trailing data")
        return value
    }

    private fun guardDepth(text: String) {
        var depth = 0
        var quote: Char? = null
        var escaped = false
        var lineComment = false
        var blockComment = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val next = text.getOrNull(i + 1)
            if (ch == '\u0000') throw JSONException("Unexpected NUL byte")
            when {
                lineComment -> if (ch == '\n' || ch == '\r') lineComment = false
                blockComment -> if (ch == '*' && next == '/') { blockComment = false; i++ }
                quote != null -> when {
                    escaped -> escaped = false
                    ch == '\\' -> escaped = true
                    ch == quote -> quote = null
                }
                ch == '/' && next == '/' -> { lineComment = true; i++ }
                ch == '/' && next == '*' -> { blockComment = true; i++ }
                ch == '#' -> lineComment = true
                ch == '"' || ch == '\'' -> quote = ch
                ch == '[' || ch == '{' -> if (++depth > MAX_DEPTH) throw JSONException("JSON nesting limit")
                ch == ']' || ch == '}' -> if (--depth < 0) throw JSONException("Unmatched container")
            }
            i++
        }
        if (depth != 0 || quote != null || blockComment) throw JSONException("Unfinished JSON")
    }

    private fun tooLarge(): ImportFormatException =
        ImportFormatException("Файл Obtainium завеликий. Ліміт: 2 МіБ.")

    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024
        const val MAX_ITEMS = 500
        private const val MAX_URL_LENGTH = 2048
        private const val MAX_DEPTH = 40

        private val UNSUPPORTED_FILTERS = listOf(
            "apkFilterRegEx", "filterReleaseTitlesByRegEx", "filterReleaseNotesByRegEx", "GHReqPrefix"
        )
    }
}
