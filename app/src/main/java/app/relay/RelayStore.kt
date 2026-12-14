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
import app.relay.data.Repo
import app.relay.data.RepoRef
import app.relay.data.Source
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

internal data class Tracked(val repo: Repo, val packageName: String? = null, val installedTag: String? = null, val includePrerelease: Boolean = false)
internal class RelayStore(context: Context) {
    val prefs = context.getSharedPreferences("relay", Context.MODE_PRIVATE)
    fun list(): List<Tracked> = runCatching {
        val a = JSONArray(prefs.getString("repos", "[]"))
        (0 until a.length()).mapNotNull { n ->
            runCatching {
                val j = a.getJSONObject(n)
                Tracked(Repo(RepoRef(Source.valueOf(j.getString("src")), j.getString("path")),
                    j.getString("name"), j.optString("summary"), j.optInt("stars")),
                    j.optString("package").ifBlank { null }, j.optString("tag").ifBlank { null }, j.optBoolean("prerelease"))
            }.getOrNull()
        }
    }.getOrDefault(emptyList())

    fun set(list: List<Tracked>) {
        val a = JSONArray()
        list.forEach {
            a.put(JSONObject().put("src", it.repo.ref.source.name).put("path", it.repo.ref.path)
                 .put("name", it.repo.name).put("summary", it.repo.description).put("stars", it.repo.stars)
                 .put("package", it.packageName.orEmpty()).put("tag", it.installedTag.orEmpty()).put("prerelease", it.includePrerelease))
        }
        prefs.edit().putString("repos", a.toString()).apply()
    }
    fun add(repo: Repo) {
        val cur = list()
        if (cur.none { it.repo.ref == repo.ref }) set(cur + Tracked(repo))
    }
    fun installed(repo: Repo, pkg: String, tag: String) {
        val cur = list()
        val row = Tracked(repo, pkg, tag, cur.firstOrNull { it.repo.ref == repo.ref }?.includePrerelease == true)
        set(if (cur.any { it.repo.ref == repo.ref }) cur.map { if (it.repo.ref == repo.ref) row else it } else cur + row)
    }
    fun sources(): Set<Source> =
        Source.entries.filter { prefs.getBoolean("source_" + it.name, true) }.toSet()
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
        for (row in store.list().take(40)) {
            val installed = packageInfo(applicationContext, row.packageName) ?: continue
            if (row.repo.ref.source !in store.sources()) continue
            try {
                val release = client.latestRelease(row.repo.ref, Build.SUPPORTED_ABIS.toList(), row.includePrerelease) ?: continue
                val key = "notified:" + row.repo.ref.webUrl
                if (isNewVersion(row.installedTag ?: installed.versionName, release.tag)
                    && store.prefs.getString(key, "") != release.tag) changed.add(row to release)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failures++ }
        }
        if (changed.isNotEmpty() && notifyUpdates(changed.map { it.first.repo.name }))
            store.prefs.edit().apply {
                changed.forEach { (row, release) -> putString("notified:" + row.repo.ref.webUrl, release.tag) }
            }.apply()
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
