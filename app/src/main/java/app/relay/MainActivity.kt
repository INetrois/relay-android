package app.relay

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.lifecycleScope
import app.relay.data.ApkAsset
import app.relay.data.AppRelease
import app.relay.data.ReleaseClient
import app.relay.data.ObtainiumImporter
import app.relay.data.Repo
import app.relay.data.RepoRef
import app.relay.data.Source
import app.relay.install.ApkInstaller
import app.relay.install.ApkRequest
import app.relay.install.ApkSource
import app.relay.install.PreparedApk
import app.relay.ui.RelayAccent
import app.relay.ui.RelayActions
import app.relay.ui.RelayIconStyle
import app.relay.ui.RelayThemeMode
import app.relay.ui.RelayUi
import app.relay.ui.RelayUiState
import app.relay.ui.RepoDetailUi
import app.relay.ui.TrackedRepoUi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private data class ReleaseStatus(val release: AppRelease?, val error: String? = null)
private data class Staged(val repo: Repo, val tag: String, val apk: PreparedApk)
private data class InstallAttempt(val repo: Repo, val tag: String, val pkg: String, val expected: Long, val started: Long)

class MainActivity : ComponentActivity() {
    private val store by lazy { RelayStore(applicationContext) }
    private val client = ReleaseClient()
    private val installer by lazy { ApkInstaller(applicationContext) }
    private var state by mutableStateOf(RelayUiState())
    private var staged by mutableStateOf<Staged?>(null)
    private var installAllowed by mutableStateOf(false)
    private var downloading = false
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var backgroundJob: Job? = null
    private var installProbe: Job? = null
    private val available = mutableMapOf<RepoRef, ReleaseStatus>()
    private val featured = listOf(
        Repo(RepoRef(Source.GITHUB,"localsend/localsend"),"LocalSend","Передавання файлів між пристроями в локальній мережі",0),
        Repo(RepoRef(Source.GITHUB,"AntennaPod/AntennaPod"),"AntennaPod","Менеджер подкастів",0),
        Repo(RepoRef(Source.GITHUB,"gsantner/markor"),"Markor","Нотатки та Markdown",0),
        Repo(RepoRef(Source.GITLAB,"fdroid/fdroidclient"),"F-Droid","Каталог вільних застосунків для Android",0),
        Repo(RepoRef(Source.GITHUB,"NeoApplications/Neo-Store"),"Neo Store","Незалежний каталог застосунків",0),
    )
    private val importDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importBackup(uri)
    }
    private val installerResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        checkAttempt(settled = true, accepted = result.resultCode == RESULT_OK)
    }
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) say("Перевірка працюватиме, але Android не показуватиме сповіщення.")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val p = store.prefs
        state = RelayUiState(
            sources = store.sources(),
            autoCheck = p.getBoolean("auto", false),
            onlyWifi = p.getBoolean("wifi", false),
            dynamicColor = p.getBoolean("dynamic", true),
            theme = choice(p.getString("theme", null), RelayThemeMode.SYSTEM),
            accent = choice(p.getString("accent", null), RelayAccent.VIOLET),
            iconStyle = choice(p.getString("icons", null), RelayIconStyle.TONAL),
        )
        state = state.copy(results = featured.filter { it.ref.source in state.sources })
        refreshRows()
        scheduleRelay(this, state.autoCheck, state.onlyWifi)
        val actions = RelayActions(
            onQuery = { query ->
                searchJob?.cancel()
                val q = query.take(240)
                state = state.copy(query = q, searching = false, searchError = null,
                    results = if (q.isBlank()) featured.filter { it.ref.source in state.sources } else state.results)
            },
            onSource = { source, enabled ->
                p.edit().putBoolean("source_" + source.name, enabled).apply()
                state = state.copy(sources = store.sources())
                search()
            },
            onSearch = ::search,
            onOpen = ::open,
            onClose = { detailJob?.cancel(); state = state.copy(detail = null) },
            onRefresh = ::refresh,
            onAutoCheck = { value ->
                p.edit().putBoolean("auto", value).apply()
                state = state.copy(autoCheck = value)
                scheduleRelay(this, value, state.onlyWifi)
                if (value && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            },
            onToggleTrack = ::toggleTracked,
            onInstall = ::download,
            onAddUrl = ::addUrl,
            onImport = { try { importDocument.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }
                catch (_: Exception) { say("Не вдалося відкрити системний вибір файлів.") } },
            onTheme = { p.edit().putString("theme", it.name).apply(); state = state.copy(theme = it) },
            onDynamic = { p.edit().putBoolean("dynamic", it).apply(); state = state.copy(dynamicColor = it) },
            onAccent = { p.edit().putString("accent", it.name).apply(); state = state.copy(accent = it) },
            onIconStyle = { p.edit().putString("icons", it.name).apply(); state = state.copy(iconStyle = it) },
            onDismissMessage = { state = state.copy(message = null) },
            onOnlyWifi = {
                p.edit().putBoolean("wifi", it).apply()
                state = state.copy(onlyWifi = it)
                scheduleRelay(this, state.autoCheck, it)
            },
            onOpenSource = { repo ->
                try { startActivity(Intent(Intent.ACTION_VIEW, repo.ref.webUrl.toUri())) }
                catch (_: Exception) { say("Немає браузера, щоб відкрити джерело.") }
            },
        )
        setContent {
            RelayUi(state, actions)
            // Keep this user-controlled; confirmation also occurs inside the Android installer.
            staged?.let { item ->
                val needsPermission = !installAllowed
                AlertDialog(onDismissRequest = { staged = null },
                    title = { Text(if (!needsPermission) "Встановити APK?" else "Дозвіл Android") },
                    text = { Text(if (!needsPermission)
                        "${item.repo.name} · ${item.tag}\nПакет: ${item.apk.packageName}\n\nПеревір джерело. Остаточне підтвердження покаже Android."
                    else "Щоб продовжити, дозволь Relay встановлювати застосунки з цього джерела в системних налаштуваннях. Потім повернись до Relay.") },
                    confirmButton = {
                        TextButton(onClick = {
                            val permission = installer.unknownSourcesSettings()
                            if (permission != null) {
                                try { startActivity(permission) }
                                catch (_: Exception) { say("Не вдалося відкрити системний дозвіл.") }
                            } else launchInstaller(item)
                        }) { Text(if (!needsPermission) "Відкрити встановлювач" else "Відкрити налаштування") }
                    },
                    dismissButton = { TextButton(onClick = { staged = null }) { Text("Скасувати") } })
            }
        }
    }

    private inline fun <reified T : Enum<T>> choice(value: String?, fallback: T): T =
        enumValues<T>().firstOrNull { it.name == value } ?: fallback

    override fun onResume() {
        super.onResume()
        refreshRows()
        installAllowed = installer.unknownSourcesSettings() == null
        checkAttempt(settled = false)
    }

    private fun say(text: String) { state = state.copy(message = text) }

    private fun search() {
        searchJob?.cancel()
        val query = state.query.trim()
        val sources = state.sources
        if (query.isEmpty()) {
            state = state.copy(results = featured.filter { it.ref.source in sources }, searching = false, searchError = null)
            return
        }
        if (sources.isEmpty()) {
            state = state.copy(results = emptyList(), searching = false, searchError = "Увімкни хоча б одне джерело.")
            return
        }
        if (query.length < 2) {
            state = state.copy(results = emptyList(), searching = false, searchError = "Введи хоча б два символи.")
            return
        }
        state = state.copy(results = emptyList(), searching = true, searchError = null)
        searchJob = lifecycleScope.launch {
            val explicit = client.parseRepoUrl(query)
            if (explicit != null) {
                if (explicit.source !in sources) {
                    state = state.copy(searching = false, searchError = "Це джерело вимкнене у налаштуваннях.")
                    return@launch
                }
                try {
                    val repo = client.repository(explicit)
                    state = state.copy(results = listOf(repo), searching = false)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { state = state.copy(searching = false, searchError = format(e)) }
                return@launch
            }
            val answers = coroutineScope {
                sources.map { src -> async {
                    try {
                        val phrase = if (src == Source.GITHUB && !query.contains(':')) "$query android" else query
                        src to Result.success(client.search(phrase, src))
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { src to Result.failure<List<Repo>>(e) }
                } }.map { it.await() }
            }
            val list = answers.flatMap { it.second.getOrDefault(emptyList()) }.distinctBy { it.ref }
            val errors = answers.mapNotNull { (src, result) -> result.exceptionOrNull()?.let {
                (if (src == Source.GITHUB) "GitHub: " else "GitLab: ") + format(it)
            } }
            state = state.copy(searching = false, results = list,
                searchError = if (list.isEmpty()) errors.joinToString("\n").ifBlank { null } else null)
            if (list.isNotEmpty() && errors.isNotEmpty()) say(errors.joinToString("\n"))
        }
    }

    private suspend fun release(repo: Repo): ReleaseStatus = try {
        ReleaseStatus(client.latestRelease(repo.ref, Build.SUPPORTED_ABIS.toList(),
            store.list().firstOrNull { it.repo.ref == repo.ref }?.includePrerelease == true))
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) { ReleaseStatus(null, format(e)) }

    private fun open(repo: Repo) {
        detailJob?.cancel()
        val row = store.list().firstOrNull { it.repo.ref == repo.ref }
        state = state.copy(detail = RepoDetailUi(repo, available[repo.ref]?.release, true,
            tracked = row != null, installedVersion = packageInfo(this, row?.packageName)?.versionName))
        detailJob = lifecycleScope.launch {
            val result = release(repo)
            available[repo.ref] = result
            if (state.detail?.repo?.ref == repo.ref) state = state.copy(detail = state.detail?.copy(
                release = result.release, busy = false, error = result.error))
            refreshRows()
        }
    }

    private fun refreshRows() {
        val rows = store.list().map { row ->
            val pkg = packageInfo(this, row.packageName)
            val status = available[row.repo.ref]
            TrackedRepoUi(row.repo, pkg?.versionName, status?.release,
                pkg != null && status?.release?.let { isNewVersion(row.installedTag ?: pkg.versionName, it.tag) } == true,
                row.packageName, status?.error)
        }
        val detail = state.detail?.let { detail ->
            val current = rows.firstOrNull { it.repo.ref == detail.repo.ref }
            detail.copy(tracked = current != null, installedVersion = current?.installedVersion)
        }
        state = state.copy(tracked = rows, detail = detail)
    }

    private fun refresh() {
        if (backgroundJob?.isActive == true) return
        val rows = store.list().filter { it.repo.ref.source in state.sources }
        if (rows.isEmpty()) { say("Спочатку додай програму до відстеження."); return }
        state = state.copy(checking = true)
        backgroundJob = lifecycleScope.launch {
            for (entry in rows.take(40)) available[entry.repo.ref] = release(entry.repo)
            refreshRows()
            state = state.copy(checking = false)
            val n = state.tracked.count { it.updateAvailable }
            val failures = rows.count { available[it.repo.ref]?.error != null }
            say(when {
                failures > 0 -> "Оновлень: $n. Не вдалося перевірити: $failures."
                n > 0 -> "Доступно оновлень: $n"
                else -> "Нових оновлень не знайдено."
            })
        }
    }

    private fun toggleTracked(repo: Repo) {
        val rows = store.list()
        if (rows.any { it.repo.ref == repo.ref }) {
            store.set(rows.filterNot { it.repo.ref == repo.ref })
            say("Відстеження вимкнено.")
        } else {
            store.add(repo)
            say("Додано до відстежуваних.")
        }
        refreshRows()
    }

    private fun addUrl(value: String) {
        if (state.adding) return
        val ref = client.parseRepoUrl(value)
        if (ref == null) { say("Встав посилання на відкритий репозиторій GitHub або GitLab.com."); return }
        state = state.copy(adding = true)
        lifecycleScope.launch {
            try {
                val repo = client.repository(ref)
                store.add(repo)
                refreshRows()
                open(repo)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(format(e)) }
            finally { state = state.copy(adding = false) }
        }
    }

    private fun importBackup(uri: Uri) {
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val input = contentResolver.openInputStream(uri)
                        ?: throw java.io.IOException("Android не зміг відкрити вибраний файл.")
                    input.use { ObtainiumImporter(client).read(it) }
                }
                val existing = store.list()
                fun key(ref: RepoRef) = if (ref.source == Source.GITHUB) ref.webUrl.lowercase() else ref.webUrl
                val keys = existing.map { key(it.repo.ref) }.toHashSet()
                val additions = result.apps.filter { keys.add(key(it.ref)) }.map {
                    Tracked(Repo(it.ref, it.name ?: it.ref.path.substringAfterLast('/'), "", 0),
                        includePrerelease = it.includePrerelease)
                }
                if (additions.isNotEmpty()) store.set(existing + additions)
                refreshRows()
                val duplicates = result.duplicates + result.apps.size - additions.size
                say("Імпортовано: " + additions.size + " · Повтори: " + duplicates + " · Пропущено: " + result.skipped)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(format(e)) }
        }
    }

    private fun download(repo: Repo, asset: ApkAsset) {
        if (downloading || staged != null) { say("Інше встановлення ще триває."); return }
        if (repo.ref.source !in state.sources) { say("Спочатку увімкни це джерело."); return }
        val release = available[repo.ref]?.release
        if (release == null || asset !in release.assets) { say("Спочатку перевір реліз повторно."); return }
        val tracked = store.list().firstOrNull { it.repo.ref == repo.ref }
        downloading = true
        say("Завантажується APK: ${asset.name}")
        lifecycleScope.launch {
            try {
                val source = if (repo.ref.source == Source.GITHUB) ApkSource.GITHUB else ApkSource.GITLAB
                val apk = installer.prepare(ApkRequest(source, asset.url, asset.sha256, tracked?.packageName))
                installAllowed = installer.unknownSourcesSettings() == null
                staged = Staged(repo, release.tag, apk)
                state = state.copy(message = null)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(format(e)) }
            finally { downloading = false }
        }
    }

    private fun launchInstaller(item: Staged) {
        val token = JSONObject().put("source", item.repo.ref.source.name).put("path", item.repo.ref.path)
            .put("name", item.repo.name).put("desc", item.repo.description).put("stars", item.repo.stars)
            .put("pkg", item.apk.packageName).put("code", item.apk.versionCode).put("tag", item.tag)
            .put("started", System.currentTimeMillis())
        store.prefs.edit().putString("attempt", token.toString()).apply()
        try {
            staged = null
            installerResult.launch(item.apk.intent)
        } catch (_: Exception) {
            store.prefs.edit().remove("attempt").apply()
            say("Не вдалося відкрити системний встановлювач.")
        }
    }

    private fun attempt(): InstallAttempt? = runCatching {
        val j = JSONObject(store.prefs.getString("attempt", null) ?: return null)
        InstallAttempt(Repo(RepoRef(Source.valueOf(j.getString("source")), j.getString("path")),
            j.getString("name"), j.optString("desc"), j.optInt("stars")), j.getString("tag"),
            j.getString("pkg"), j.getLong("code"), j.getLong("started"))
    }.getOrNull()

    private fun checkAttempt(settled: Boolean, accepted: Boolean = false) {
        val record = attempt() ?: return
        if (!settled && installProbe?.isActive == true) return
        installProbe?.cancel()
        installProbe = lifecycleScope.launch {
            delay(if (settled) 700 else 220)
            val match = packageInfo(this@MainActivity, record.pkg)?.let {
                it.code() == record.expected && it.lastUpdateTime >= record.started - 3000
            } == true
            if (match || accepted) {
                store.installed(record.repo, record.pkg, record.tag)
                refreshRows()
                store.prefs.edit().remove("attempt").apply()
                say(if (match) "Встановлено: ${record.repo.name}" else "Android підтвердив встановлення.")
            } else if (settled || System.currentTimeMillis() - record.started > 900_000L) {
                store.prefs.edit().remove("attempt").apply()
                if (settled) say("Встановлення скасовано або Android не підтвердив результат.")
            }
        }
    }

    private fun format(e: Throwable): String = e.localizedMessage?.take(240)?.takeIf { it.isNotBlank() }
        ?: "Щось пішло не так. Спробуй ще раз."
}
