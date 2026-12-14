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
import app.relay.data.RepoApiException
import app.relay.data.apkFlavor
import app.relay.data.recommendedApk
import app.relay.data.exactSearchRef
import app.relay.data.ObtainiumImporter
import app.relay.data.Repo
import app.relay.data.RepoRef
import app.relay.data.RepoIcons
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
private data class Staged(val repo: Repo, val tag: String, val apk: PreparedApk, val assetName: String)
private data class InstallAttempt(val repo: Repo, val tag: String, val pkg: String, val expected: Long, val started: Long, val assetName: String?)
private data class ReleaseCheck(val repo: Repo, val detailed: Boolean = false)
private const val FOREGROUND_CHECKS_PER_SOURCE = 12

class MainActivity : ComponentActivity() {
    private val store by lazy { RelayStore(applicationContext) }
    private val client = ReleaseClient()
    private val installer by lazy { ApkInstaller(applicationContext) }
    private var state by mutableStateOf(RelayUiState())
    private var staged by mutableStateOf<Staged?>(null)
    private var installAllowed by mutableStateOf(false)
    private var downloading = false
    private var searchJob: Job? = null
    private var checkJob: Job? = null
    private var installProbe: Job? = null
    private var activeCheck: String? = null
    private val available = mutableMapOf<String, ReleaseStatus>()
    private val pendingChecks = linkedMapOf<String, ReleaseCheck>()
    private val detailedChecks = mutableSetOf<String>()
    private var reportCheckedKeys: Set<String>? = null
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
        // A large import is saved in full. Give repos not reached by its first batch a turn later.
        val queuedBefore = store.list().filter { store.checkedAt(it.repo.ref) == 0L }
        if (queuedBefore.isNotEmpty()) queueChecks(queuedBefore.map { it.repo })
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
            onClose = { state = state.copy(detail = null) },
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
            onSaveAuthor = ::saveAuthor,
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

    private fun saveAuthor(repo: Repo, value: String?) {
        try {
            store.saveAuthorOverride(repo.ref, value)
            refreshRows()
        } catch (e: IllegalArgumentException) {
            say(format(e))
        }
    }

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
            val explicit = client.exactSearchRef(query)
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

    private suspend fun release(repo: Repo, detailed: Boolean): ReleaseStatus {
        if (repo.ref.source !in state.sources) return ReleaseStatus(null, "Це джерело вимкнене.")
        if (store.sourceCoolingDown(repo.ref.source)) return ReleaseStatus(null, "Ліміт запитів. Спробуй пізніше.")
        return try {
            val found = client.latestRelease(repo.ref, Build.SUPPORTED_ABIS.toList(),
                store.find(repo.ref)?.includePrerelease == true, maxPages = if (detailed) 3 else 1)
            if (store.find(repo.ref) != null) {
                store.markChecked(repo.ref)
                if (found != null) store.recordBaseline(repo.ref, found.tag)
            }
            ReleaseStatus(found)
        } catch (e: CancellationException) { throw e }
        catch (e: RepoApiException) {
            if (e.isRateLimited) store.recordRateLimit(e)
            ReleaseStatus(null, format(e))
        } catch (e: Exception) { ReleaseStatus(null, format(e)) }
    }

    private fun open(repo: Repo) {
        val stored = store.find(repo.ref)
        val target = stored?.repo ?: repo
        state = state.copy(detail = RepoDetailUi(target))
        queueChecks(listOf(target), detailed = true)
    }

    private fun refreshRows() {
        val rows = store.list().map { row ->
            val pkg = packageInfo(this, row.packageName)
            val key = repoKey(row.repo.ref)
            val status = available[key]
            TrackedRepoUi(
                repo = row.repo, installedVersion = pkg?.versionName, latest = status?.release,
                updateAvailable = pkg != null && status?.release?.let { isNewVersion(row.installedTag ?: pkg.versionName, it.tag) } == true,
                packageName = row.packageName, error = status?.error,
                checking = key == activeCheck || key in pendingChecks, checked = status != null,
                authorOverride = store.authorOverride(row.repo.ref),
            )
        }
        val detail = state.detail?.let { detail ->
            val key = repoKey(detail.repo.ref)
            val current = rows.firstOrNull { repoKey(it.repo.ref) == key }
            val status = available[key]
            val assets = status?.release?.assets.orEmpty()
            val tracked = store.find(detail.repo.ref)
            detail.copy(
                tracked = current != null, installedVersion = current?.installedVersion,
                release = status?.release, error = status?.error,
                busy = key == activeCheck || key in pendingChecks,
                authorOverride = store.authorOverride(detail.repo.ref),
                recommended = recommendedApk(assets, Build.SUPPORTED_ABIS.toList(), tracked?.installedFlavor,
                    installedFlavorUnknown = tracked?.packageName != null && tracked.installedFlavor == null),
            )
        }
        state = state.copy(tracked = rows, detail = detail, checking = activeCheck != null || pendingChecks.isNotEmpty())
    }

    private fun queueChecks(repos: List<Repo>, detailed: Boolean = false, manualReport: Boolean = false): Int {
        val checks = mutableListOf<String>()
        val perSource = mutableMapOf<Source, Int>()
        repos.distinctBy { repoKey(it.ref) }.forEach { repo ->
            val key = repoKey(repo.ref)
            if (repo.ref.source !in state.sources) {
                if (detailed) available[key] = ReleaseStatus(null, "Це джерело вимкнене.")
                return@forEach
            }
            if (store.sourceCoolingDown(repo.ref.source)) {
                available[key] = ReleaseStatus(null, "Ліміт запитів. Спробуй пізніше.")
                return@forEach
            }
            if (key == activeCheck) return@forEach
            val n = perSource.getOrDefault(repo.ref.source, 0)
            if (!detailed && n >= FOREGROUND_CHECKS_PER_SOURCE) return@forEach
            perSource[repo.ref.source] = n + 1
            val request = pendingChecks[key] ?: ReleaseCheck(repo, detailed)
            pendingChecks[key] = if (detailed) request.copy(detailed = true) else request
            if (detailed) detailedChecks.add(key)
            checks.add(key)
        }
        if (manualReport) reportCheckedKeys = checks.toSet().takeIf { it.isNotEmpty() }
        refreshRows()
        if (checkJob?.isActive != true && pendingChecks.isNotEmpty()) {
            checkJob = lifecycleScope.launch {
                try {
                    while (pendingChecks.isNotEmpty()) {
                        val key = detailedChecks.firstOrNull { it in pendingChecks } ?: pendingChecks.keys.first()
                        detailedChecks.remove(key)
                        val check = pendingChecks.remove(key) ?: continue
                        activeCheck = key
                        refreshRows()
                        available[key] = release(check.repo, check.detailed)
                        activeCheck = null
                        refreshRows()
                        if (pendingChecks.isNotEmpty()) delay(250)
                    }
                } finally {
                    activeCheck = null
                    checkJob = null
                    refreshRows()
                }
                reportCheckedKeys?.let { keys ->
                    reportCheckedKeys = null
                    val count = state.tracked.count { repoKey(it.repo.ref) in keys && it.updateAvailable }
                    val failures = keys.count { available[it]?.error != null }
                    say("Перевірено: ${keys.size} · Оновлень: $count" + if (failures > 0) " · Помилок: $failures" else "")
                }
            }
        }
        return checks.size
    }

    private fun refresh() {
        if (state.checking) return
        val rows = store.list().filter { it.repo.ref.source in state.sources }
        if (rows.isEmpty()) { say("Спочатку додай програму з увімкненого джерела."); return }
        val uncheckedFirst = rows.sortedBy { store.checkedAt(it.repo.ref) }
        if (queueChecks(uncheckedFirst.map { it.repo }, manualReport = true) == 0) {
            say("Джерела тимчасово обмежили запити. Спробуй пізніше.")
        }
    }

    private fun toggleTracked(repo: Repo) {
        val row = store.find(repo.ref)
        if (row != null) {
            store.remove(repo.ref)
            val key = repoKey(repo.ref)
            if (state.detail?.let { repoKey(it.repo.ref) } != key) {
                pendingChecks.remove(key)
                detailedChecks.remove(key)
            }
            refreshRows()
            say("Відстеження вимкнено.")
        } else {
            store.add(repo)
            val started = queueChecks(listOf(repo))
            if (started == 0) say("Додано до відстежуваних.")
        }
    }

    private fun addUrl(value: String) {
        val ref = client.parseRepoUrl(value)
        if (ref == null) { say("Встав посилання на відкритий репозиторій GitHub або GitLab.com."); return }
        val existing = store.find(ref)
        val repo = existing?.repo ?: Repo(ref, ref.path.substringAfterLast('/'), "", 0)
        if (existing == null) store.add(repo)
        open(repo)
        if (existing != null) say("Цей репозиторій уже відстежується.")
        else if (ref.source !in state.sources) say("Додано до відстежуваних. Це джерело вимкнене.")
    }

    private fun importBackup(uri: Uri) {
        lifecycleScope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val input = contentResolver.openInputStream(uri)
                        ?: throw java.io.IOException("Android не зміг відкрити вибраний файл.")
                    input.use { ObtainiumImporter(client).read(it) }
                }
                val candidates = result.apps.map {
                    Tracked(Repo(it.ref, it.name ?: it.ref.path.substringAfterLast('/'), "", 0),
                        includePrerelease = it.includePrerelease)
                }
                val additions = store.addDistinct(candidates)
                val started = queueChecks(additions.map { it.repo })
                val duplicates = result.duplicates + result.apps.size - additions.size
                say("Імпортовано: ${additions.size} · Повтори: $duplicates · Пропущено: ${result.skipped}" +
                    (if (started > 0) "\nПеревіряю: $started." else "") +
                    (if (started < additions.size) " Інші доступні з «Перевірити»." else ""))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(format(e)) }
        }
    }

    private fun download(repo: Repo, asset: ApkAsset) {
        if (downloading || staged != null) { say("Інше встановлення ще триває."); return }
        if (repo.ref.source !in state.sources) { say("Спочатку увімкни це джерело."); return }
        val release = available[repoKey(repo.ref)]?.release
        if (release == null || asset !in release.assets) { say("Спочатку перевір реліз повторно."); return }
        val tracked = store.find(repo.ref)
        downloading = true
        say("Завантажується APK: ${asset.name}")
        lifecycleScope.launch {
            try {
                val source = if (repo.ref.source == Source.GITHUB) ApkSource.GITHUB else ApkSource.GITLAB
                val apk = installer.prepare(ApkRequest(source, asset.url, asset.sha256, tracked?.packageName))
                installAllowed = installer.unknownSourcesSettings() == null
                staged = Staged(repo, release.tag, apk, asset.name)
                state = state.copy(message = null)
                RepoIcons.rememberDownloaded(this@MainActivity, repo.ref, apk.archiveFile, apk.packageName)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { say(format(e)) }
            finally { downloading = false }
        }
    }

    private fun launchInstaller(item: Staged) {
        val token = JSONObject().put("source", item.repo.ref.source.name).put("path", item.repo.ref.path)
            .put("name", item.repo.name).put("desc", item.repo.description).put("stars", item.repo.stars)
            .put("pkg", item.apk.packageName).put("code", item.apk.versionCode).put("tag", item.tag)
            .put("started", System.currentTimeMillis()).put("asset", item.assetName)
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
            j.getString("pkg"), j.getLong("code"), j.getLong("started"), j.optString("asset").ifBlank { null })
    }.getOrNull()

    private fun checkAttempt(settled: Boolean, accepted: Boolean = false) {
        val record = attempt() ?: return
        if (!settled && installProbe?.isActive == true) return
        installProbe?.cancel()
        installProbe = lifecycleScope.launch {
            var confirmed = false
            for (probe in 0 until if (accepted) 5 else 1) {
                delay(if (settled) 650 else 220)
                confirmed = packageInfo(this@MainActivity, record.pkg)?.let {
                    it.code() == record.expected && it.lastUpdateTime >= record.started - 1000
                } == true
                if (confirmed) break
            }
            if (confirmed) {
                store.installed(record.repo, record.pkg, record.tag, record.assetName?.let(::apkFlavor) ?: "!manual")
                refreshRows()
                store.prefs.edit().remove("attempt").apply()
                say("Встановлено: ${record.repo.name}")
            } else if (accepted) {
                // Some APKS have no launcher and remain invisible to Relay. Do not claim installation.
                say("Встановлювач закрився, але Relay ще не бачить встановлену версію.")
            } else if (settled || System.currentTimeMillis() - record.started > 900_000L) {
                store.prefs.edit().remove("attempt").apply()
                if (settled) say("Встановлення скасовано або Android не підтвердив результат.")
            }
        }
    }

    private fun format(e: Throwable): String = e.localizedMessage?.take(240)?.takeIf { it.isNotBlank() }
        ?: "Щось пішло не так. Спробуй ще раз."
}
