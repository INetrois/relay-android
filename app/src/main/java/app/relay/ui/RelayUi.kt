package app.relay.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.relay.data.Repo
import app.relay.data.RepoRef
import app.relay.data.Source
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: Glyph) {
    MARKET("Каталог", Glyph.MARKET), LIBRARY("Мої програми", Glyph.LIBRARY), SETTINGS("Налаштування", Glyph.SETTINGS)
}
private data class RelayPage(val tab: Tab, val detail: RepoRef? = null)
internal fun Source.display() = if (this == Source.GITHUB) "GitHub" else "GitLab"

@Composable
fun RelayUi(state: RelayUiState, actions: RelayActions) = RelayTheme(state) {
    var tab by rememberSaveable { mutableStateOf(Tab.MARKET) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val requested = rememberSaveable { mutableStateOf("") }
    val tabState = rememberSaveableStateHolder()
    var recentDetail by remember { mutableStateOf<RepoDetailUi?>(null) }
    SideEffect {
        state.detail?.let { recentDetail = it }
    }
    val page = RelayPage(tab, state.detail?.repo?.ref)
    val enterOffset = with(LocalDensity.current) { 13.dp.roundToPx() }
    val snack = remember { SnackbarHostState() }
    val updateCount = state.tracked.count { it.updateAvailable }
    LaunchedEffect(state.message) {
        state.message?.let {
            snack.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Short)
            actions.onDismissMessage()
        }
    }
    BackHandler(state.detail != null) { actions.onClose() }
    BackHandler(state.detail == null && tab != Tab.MARKET) { tab = Tab.MARKET }

    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.surface)) {
        val rail = maxWidth >= 720.dp
        val wide = maxWidth >= 950.dp
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!rail && state.detail == null) {
                    NavigationBar(containerColor = colors.surfaceContainerLow) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(tab == t, { tab = t },
                                icon = { NavGlyph(t, updateCount) },
                                label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                        }
                    }
                }
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (rail && state.detail == null) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = colors.surfaceContainerLow,
                        header = {
                            Surface(color = colors.primaryContainer, shape = RoundedCornerShape(15.dp)) {
                                RelayGlyph(Glyph.RELAY, "Relay", colors.onPrimaryContainer, Modifier.padding(10.dp))
                            }
                            Spacer(Modifier.height(12.dp))
                        },
                    ) {
                        Tab.entries.forEach { t ->
                            NavigationRailItem(tab == t, { tab = t },
                                icon = { NavGlyph(t, updateCount) },
                                label = { Text(t.label, maxLines = 1, overflow = TextOverflow.Ellipsis) })
                        }
                    }
                }
                Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.TopCenter) {
                    val content = Modifier.widthIn(max = 955.dp).fillMaxSize()
                    AnimatedContent(
                        targetState = page,
                        modifier = content,
                        label = "Relay screen",
                        transitionSpec = {
                            val opening = targetState.detail != null && initialState.detail == null
                            val closing = targetState.detail == null && initialState.detail != null
                            val direction = if(closing || (!opening && targetState.tab.ordinal < initialState.tab.ordinal)) -1 else 1
                            val distance = enterOffset / if(opening || closing) 1 else 2
                            (fadeIn(tween(155, delayMillis = 25)) +
                                slideInHorizontally(tween(190)) { direction * distance })
                                .togetherWith(fadeOut(tween(115)) +
                                    slideOutHorizontally(tween(150)) { -direction * distance / 2 })
                        },
                    ) { target ->
                        if (target.detail != null) {
                            val d = state.detail?.takeIf { it.repo.ref == target.detail }
                                ?: recentDetail?.takeIf { it.repo.ref == target.detail }
                            if (d != null) Detail(Modifier.fillMaxSize(), state.copy(detail = d), actions)
                        } else {
                            tabState.SaveableStateProvider(target.tab.name) {
                                when(target.tab) {
                                    Tab.MARKET -> Market(Modifier.fillMaxSize(),state,actions,wide,requested) { adding = true }
                                    Tab.LIBRARY -> Library(Modifier.fillMaxSize(),state,actions,{ adding = true }) { tab = Tab.MARKET }
                                    Tab.SETTINGS -> Settings(Modifier.fillMaxSize(),state,actions) { adding = true }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (adding) AddDialog(state.adding, onDismiss = { adding = false }, submit = { adding = false; actions.onAddUrl(it) })
}

@Composable
private fun NavGlyph(t: Tab, count: Int) {
    BadgedBox(badge = { if (t == Tab.LIBRARY && count > 0) Badge { Text(if (count > 99) "99+" else count.toString()) } }) {
        RelayGlyph(t.icon)
    }
}

@Composable
internal fun Headline(title: String, action: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 7.dp).heightIn(min = 50.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f).semantics { heading() })
        action?.invoke()
    }
}

@Composable
private fun Market(modifier: Modifier, s: RelayUiState, a: RelayActions, wide: Boolean, requested: MutableState<String>, add: () -> Unit) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val text = s.query.trim()
    val queued = text.length >= 2 && requested.value != text
    val launchSearch = {
        requested.value = text
        focus.clearFocus()
        a.onSearch()
    }
    LaunchedEffect(text) {
        if (text.isBlank()) requested.value = ""
        else if (text.length >= 2 && requested.value != text) {
            delay(430)
            if (requested.value != text) {
                requested.value = text
                a.onSearch()
            }
        }
    }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Headline("Каталог") {
                FilledTonalIconButton(onClick = add, modifier = Modifier.size(48.dp)) { RelayGlyph(Glyph.PLUS, "Додати репозиторій") }
            }
        }
        item {
            TextField(
                value = s.query, onValueChange = a.onQuery, modifier = Modifier.fillMaxWidth(),
                singleLine = true, placeholder = { Text("Назва або посилання") },
                leadingIcon = { RelayGlyph(Glyph.SEARCH,"Пошук") },
                trailingIcon = {
                    if (s.query.isNotEmpty()) IconButton(onClick = { a.onQuery("") }) { RelayGlyph(Glyph.CLOSE, "Очистити пошук") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (text.length >= 2) launchSearch() }),
                shape = RoundedCornerShape(24.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainer,
                    unfocusedContainerColor = colors.surfaceContainerLow,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 3.dp,bottom = 4.dp)) {
                Source.entries.forEach { source ->
                    FilterChip(source in s.sources, { a.onSource(source, source !in s.sources) }, { Text(source.display()) },
                        leadingIcon = if(source in s.sources) ({ RelayGlyph(Glyph.CHECK, size = 16) }) else null)
                }
            }
        }
        item(key = "searchProgress") {
            AnimatedVisibility(s.searching || queued, enter = fadeIn(tween(110)), exit = fadeOut(tween(100))) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        s.searchError?.let { error ->
            if (!queued) item { Notice(Glyph.ERROR, "Не вдалося виконати пошук", error, "Повторити", a.onSearch) }
        }
        when {
            s.sources.isEmpty() -> if(s.searchError == null) item {
                Notice(Glyph.GIT,"Джерела вимкнено","Увімкни GitHub або GitLab.")
            }
            text.length == 1 -> item { Notice(Glyph.SEARCH, "Введи хоча б два символи") }
            !queued && !s.searching && s.results.isNotEmpty() -> {
                item { SectionTitle(if(text.isEmpty()) "Добірка" else "Результати") }
                if (wide) {
                    itemsIndexed(s.results.chunked(2)) { _, pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            pair.forEach { repo ->
                                Box(Modifier.weight(1f)) {
                                    RepoCard(repo, s.tracked.firstOrNull { it.repo.ref == repo.ref }, roundedRow(0,1), onClick = { a.onOpen(repo) })
                                }
                            }
                            if(pair.size==1) Spacer(Modifier.weight(1f))
                        }
                    }
                } else {
                    itemsIndexed(s.results,key = { _, repo -> repo.ref.source.name + ':' + repo.ref.path }) { index, repo ->
                        RepoCard(repo, s.tracked.firstOrNull { it.repo.ref == repo.ref }, roundedRow(index,s.results.size), onClick = { a.onOpen(repo) })
                    }
                }
            }
            text.isEmpty() -> item { Notice(Glyph.GIT,"Маєш посилання?","Додай публічний репозиторій до «Мої програми».","Додати репозиторій",add) }
            !queued && !s.searching && s.searchError == null -> item { Notice(Glyph.SEARCH,"Нічого не знайдено","Спробуй іншу назву або встав посилання.") }
        }
    }
}

internal fun roundedRow(index: Int, count: Int) = RoundedCornerShape(
    topStart = if(index==0) 22.dp else 8.dp,
    topEnd = if(index==0) 22.dp else 8.dp,
    bottomStart = if(index==count-1) 22.dp else 8.dp,
    bottomEnd = if(index==count-1) 22.dp else 8.dp,
)

@Composable
internal fun SectionTitle(title: String, suffix: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, top = 9.dp, bottom = 3.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() },
            color = MaterialTheme.colorScheme.onSurface)
        suffix?.invoke()
    }
}

@Composable
internal fun Notice(glyph: Glyph, title: String, text: String? = null, button: String? = null, click: () -> Unit = {}) {
    val c = MaterialTheme.colorScheme
    Surface(color = c.surfaceContainerLow, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Top) {
            Box(Modifier.padding(top = 1.dp)) { RelayGlyph(glyph, color = c.primary, size = 23) }
            Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                text?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
                button?.let { TextButton(click) { Text(it) } }
            }
        }
    }
}

@Composable
internal fun RepoCard(repo: Repo, tracking: TrackedRepoUi?, shape: RoundedCornerShape, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Surface(onClick = onClick, color = c.surfaceContainerLow, shape = shape, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.heightIn(min = 72.dp).padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RepoArtwork(repo, Modifier.size(48.dp), packageName = tracking?.packageName)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(repo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(repo.ref.path + " · " + repo.ref.source.display(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (repo.description.isNotBlank()) Text(repo.description, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
            }
            RelayGlyph(Glyph.RIGHT, size = 17, color = c.onSurfaceVariant)
        }
    }
}

@Composable
private fun AddDialog(busy: Boolean, onDismiss: () -> Unit, submit: (String) -> Unit) {
    var url by rememberSaveable { mutableStateOf("") }
    val valid = remember(url) {
        val uri = Uri.parse(url.trim())
        uri.scheme == "https" && uri.host?.lowercase() in setOf("github.com","gitlab.com") && uri.userInfo == null &&
            uri.pathSegments.size >= 2 && uri.query == null && uri.fragment == null
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Додати репозиторій") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Програма з’явиться в «Мої програми», навіть якщо її ще не встановлено.")
                OutlinedTextField(url, { url = it }, label = { Text("HTTPS-посилання") }, singleLine = true,
                    supportingText = { if(url.isNotBlank()&&!valid) Text("Потрібне посилання на GitHub або GitLab.") },
                    isError = url.isNotBlank() && !valid, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth())
            }
        }, confirmButton = { Button({ submit(url.trim()) }, enabled=valid&&!busy) { Text("Додати") } },
        dismissButton = { TextButton(onDismiss) { Text("Скасувати") } })
}
