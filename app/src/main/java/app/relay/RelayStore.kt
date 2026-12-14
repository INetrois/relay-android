package app.relay

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import app.relay.data.AppRelease
import app.relay.data.ReleaseClient
import app.relay.data.RepoApiException
import app.relay.data.Repo
import app.relay.data.RepoRef
import app.relay.data.Source
import app.relay.data.normalizeAuthorOverride
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class Tracked(
    val repo: Repo,
    val packageName: String? = null,
    val installedTag: String? = null,
    val includePrerelease: Boolean = false,
    val installedFlavor: String? = null,
)

internal fun repoKey(ref: RepoRef): String =
    if (ref.source == Source.GITHUB) ref.webUrl.lowercase(java.util.Locale.ROOT) else ref.webUrl

internal fun authorPreferenceKey(ref: RepoRef): String = "author:" + repoKey(ref)

internal class RelayStore(context: Context) {
    val prefs = context.getSharedPreferences("relay", Context.MODE_PRIVATE)

    fun list(): List<Tracked> = runCatching {
        val a = JSONArray(prefs.getString("repos", "[]"))
        (0 until a.length()).mapNotNull { n ->
            runCatching {
                val j = a.getJSONObject(n)
                Tracked(Repo(RepoRef(Source.valueOf(j.getString("src")), j.getString("path")),
                    j.getString("name"), j.optString("summary"), j.optInt("stars")),
                    j.optString("package").ifBlank { null }, j.optString("tag").ifBlank { null },
                    j.optBoolean("prerelease"), j.optString("flavor").ifBlank { null })
            }.getOrNull()
        }.distinctBy { repoKey(it.repo.ref) }
    }.getOrDefault(emptyList())

    fun find(ref: RepoRef): Tracked? = list().firstOrNull { repoKey(it.repo.ref) == repoKey(ref) }

    fun authorOverride(ref: RepoRef): String? = prefs.getString(authorPreferenceKey(ref), null)

    fun saveAuthorOverride(ref: RepoRef, value: String?) {
        val key = authorPreferenceKey(ref)
        val normalized = normalizeAuthorOverride(value)
        prefs.edit().apply {
            if (normalized == null) remove(key) else putString(key, normalized)
        }.apply()
    }

    private fun set(list: List<Tracked>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("src", it.repo.ref.source.name).put("path", it.repo.ref.path)
                .put("name", it.repo.name).put("summary", it.repo.description).put("stars", it.repo.stars)
                .put("package", it.packageName.orEmpty()).put("tag", it.installedTag.orEmpty())
                .put("prerelease", it.includePrerelease).put("flavor", it.installedFlavor.orEmpty()))
        }
        prefs.edit().putString("repos", a.toString()).apply()
    }

    fun add(repo: Repo) { addDistinct(listOf(Tracked(repo))) }

    fun addDistinct(rows: List<Tracked>): List<Tracked> {
        val existing = list()
        val seen = existing.mapTo(mutableSetOf()) { repoKey(it.repo.ref) }
        val added = rows.filter { seen.add(repoKey(it.repo.ref)) }
        if (added.isNotEmpty()) set(existing + added)
        return added
    }

    fun remove(ref: RepoRef) {
        val key = repoKey(ref)
        set(list().filterNot { repoKey(it.repo.ref) == key })
        prefs.edit().remove("seen:$key").remove("notified:$key").remove("checked:$key").apply()
    }

    fun installed(repo: Repo, pkg: String, tag: String, flavor: String) {
        val cur = list()
        val key = repoKey(repo.ref)
        val previous = cur.firstOrNull { repoKey(it.repo.ref) == key }
        val row = Tracked(repo, pkg, tag, previous?.includePrerelease == true, flavor)
        set(if (previous == null) cur + row else cur.map { if (repoKey(it.repo.ref) == key) row else it })
        markSeen(repo.ref, tag)
    }

    fun sources(): Set<Source> =
        Source.entries.filter { prefs.getBoolean("source_" + it.name, true) }.toSet()

    fun sourceCoolingDown(source: Source): Boolean =
        prefs.getLong("rate-limit:" + source.name, 0L) > System.currentTimeMillis()

    fun recordRateLimit(error: RepoApiException) {
        val now = System.currentTimeMillis()
        val end = (error.retryAtMillis ?: now + 60_000L).coerceIn(now + 15_000L, now + 24 * 60 * 60 * 1000L)
        val key = "rate-limit:" + error.source.name
        if (end > prefs.getLong(key, 0L)) prefs.edit().putLong(key, end).apply()
    }

    fun checkedAt(ref: RepoRef): Long = prefs.getLong("checked:" + repoKey(ref), 0L)
    fun markChecked(ref: RepoRef) {
        prefs.edit().putLong("checked:" + repoKey(ref), System.currentTimeMillis()).apply()
    }

    fun seenTag(ref: RepoRef): String? = prefs.getString("seen:" + repoKey(ref), null)
    fun markSeen(ref: RepoRef, tag: String) { prefs.edit().putString("seen:" + repoKey(ref), tag).apply() }
    fun recordBaseline(ref: RepoRef, tag: String) { if (seenTag(ref) == null) markSeen(ref, tag) }
}

@Suppress("DEPRECATION")
internal fun packageInfo(context: Context, name: String?): PackageInfo? =
    if (name == null) null else runCatching { context.packageManager.getPackageInfo(name, 0) }.getOrNull()

@Suppress("DEPRECATION")
internal fun PackageInfo.code(): Long =
    if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()

internal fun isNewVersion(installed: String?, candidate: String): Boolean {
    val current = installed ?: return false
    fun normalized(s: String) = s.trim().lowercase().removePrefix("v")
    val a = normalized(candidate)
    val b = normalized(current)
    if (a == b) return false
    val core = Regex("^[0-9]+(?:\\.[0-9]+){0,5}(?:(?:[-+_])[a-z0-9._+-]+)?$")
    if (!core.matches(a) || !core.matches(b)) return true // tags need not be semantic; caller uses the latest published release.
    fun values(s: String) = s.takeWhile { it.isDigit() || it == '.' }.split(".").map { it.toLongOrNull() ?: 0L }
    val av = values(a)
    val bv = values(b)
    for (i in 0 until maxOf(av.size, bv.size)) {
        val x = av.getOrElse(i) { 0 }
        val y = bv.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return '-' !in a && '-' in b
}

private const val WORK_KEY = "relay_release_poll"
private const val CHANNEL = "relay_updates"

internal fun scheduleRelay(context: Context, enabled: Boolean, wifi: Boolean) {
    val wm = WorkManager.getInstance(context)
    if (!enabled) {
        wm.cancelUniqueWork(WORK_KEY)
        return
    }
    val req = PeriodicWorkRequestBuilder<RelayWorker>(1, TimeUnit.DAYS)
        .setConstraints(Constraints.Builder()
            .setRequiredNetworkType(if (wifi) NetworkType.UNMETERED else NetworkType.CONNECTED).build())
        .build()
    wm.enqueueUniquePeriodicWork(WORK_KEY, ExistingPeriodicWorkPolicy.UPDATE, req)
}

class RelayWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val store = RelayStore(applicationContext)
        if (!store.prefs.getBoolean("auto", false)) return Result.success()
        val client = ReleaseClient()
        val changed = mutableListOf<Pair<Tracked,AppRelease>>()
        var failures = 0
        val enabled = store.sources()
        val rows = store.list().filter { it.repo.ref.source in enabled }
        if (rows.isEmpty()) return Result.success()
        val page = store.prefs.getInt("worker-scan-offset", 0).coerceAtLeast(0) % rows.size
        val batch = (rows.drop(page) + rows.take(page)).take(24)
        for (row in batch) {
            val source = row.repo.ref.source
            if (store.sourceCoolingDown(source)) continue
            val installed = packageInfo(applicationContext, row.packageName)
            try {
                val release = client.latestRelease(row.repo.ref, Build.SUPPORTED_ABIS.toList(), row.includePrerelease, maxPages = 1)
                store.markChecked(row.repo.ref)
                if (release == null) continue
                val notified = "notified:" + repoKey(row.repo.ref)
                val baseline = if (installed != null) row.installedTag ?: installed.versionName else store.seenTag(row.repo.ref)
                if (baseline == null) {
                    // First check is a baseline, not an update notification.
                    store.markSeen(row.repo.ref, release.tag)
                } else if (isNewVersion(baseline, release.tag) &&
                    store.prefs.getString(notified, "") != release.tag) {
                    changed.add(row to release)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: RepoApiException) {
                if (e.isRateLimited) store.recordRateLimit(e) else failures++
            }
            catch (_: Exception) { failures++ }
        }
        store.prefs.edit().putInt("worker-scan-offset", (page + batch.size) % rows.size).apply()
        if (changed.isNotEmpty() && notifyUpdates(changed.map { it.first.repo.name })) {
            store.prefs.edit().apply {
                changed.forEach { (row, release) ->
                    putString("notified:" + repoKey(row.repo.ref), release.tag)
                    putString("seen:" + repoKey(row.repo.ref), release.tag)
                }
            }.apply()
        }
        return if (failures > 0 && runAttemptCount < 2) Result.retry() else Result.success()
    }

    private fun notifyUpdates(names: List<String>): Boolean {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return false
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return false
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Оновлення Relay", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val target = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val intent = PendingIntent.getActivity(ctx, 7, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(11, Notification.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.relay_logo)
            .setContentTitle("Доступні оновлення: " + names.size)
            .setContentText(names.take(4).joinToString(", "))
            .setContentIntent(intent).setAutoCancel(true).build())
        return true
    }
}
