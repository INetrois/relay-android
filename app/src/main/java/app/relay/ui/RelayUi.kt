package app.relay.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.relay.data.ApkAsset
import app.relay.data.Repo
import app.relay.data.Source
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

private enum class Tab(val label: String, val icon: Glyph) {
    MARKET("Каталог", Glyph.MARKET), LIBRARY("Мої програми", Glyph.LIBRARY), SETTINGS("Налаштування", Glyph.SETTINGS)
}
internal fun Source.display() = if (this == Source.GITHUB) "GitHub" else "GitLab"

@Composable
fun RelayUi(state: RelayUiState, actions: RelayActions) = RelayTheme(state) {
    var tab by rememberSaveable { mutableStateOf(Tab.MARKET) }
    var adding by rememberSaveable { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snack.showSnackbar(it, withDismissAction = true, duration = SnackbarDuration.Short)
            actions.onDismissMessage()
        }
    }
    BackHandler(state.detail != null) { actions.onClose() }
    BackHandler(state.detail == null && tab != Tab.MARKET) { tab = Tab.MARKET }

    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        val rail = maxWidth >= 720.dp
        val wide = maxWidth >= 1024.dp
        val insets = WindowInsets.safeDrawing
        Scaffold(
            snackbarHost = { SnackbarHost(snack) },
            contentWindowInsets = insets,
            bottomBar = {
                if (!rail && state.detail == null) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(tab == t, { tab = t },
                                icon = { NavGlyph(t, state.tracked.count { it.updateAvailable }) },
                                label = { Text(t.label, maxLines = 1) })
                        }
                    }
                }
            }
        ) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                if (rail && state.detail == null) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        header = {
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(18.dp)) {
                                RelayGlyph(Glyph.RELAY, "Relay", MaterialTheme.colorScheme.onPrimaryContainer, Modifier.padding(13.dp))
                            }
                            Spacer(Modifier.height(14.dp))
                        },
                    ) {
                        Tab.entries.forEach { t ->
                            NavigationRailItem(tab == t, { tab = t },
                                icon = { NavGlyph(t, state.tracked.count { it.updateAvailable }) },
                                label = { Text(t.label, maxLines = 1) })
                        }
                    }
                }
                Box(Modifier.fillMaxHeight().weight(1f), contentAlignment = Alignment.TopCenter) {
                    val content = Modifier.widthIn(max = 1050.dp).fillMaxSize()
                    when {
                        state.detail != null -> Detail(content, state, actions)
                        tab == Tab.MARKET -> Market(content, state, actions, wide) { adding = true }
                        tab == Tab.LIBRARY -> Library(content, state, actions, { adding = true }) { tab = Tab.MARKET }
                        else -> Settings(content, state, actions) { adding = true }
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
internal fun Headline(kicker: String, title: String, desc: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(kicker, style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 1.35.sp),
                color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            Text(title, style = MaterialTheme.typography.displayMedium, modifier = Modifier.semantics { heading() })
            desc?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
        action?.invoke()
    }
}

@Composable
private fun Market(modifier: Modifier, s: RelayUiState, a: RelayActions, wide: Boolean, add: () -> Unit) {
    val focus = LocalFocusManager.current
    val recent = listOf("LocalSend", "AntennaPod", "Feeder")
    val requested = remember { mutableStateOf(s.query.trim()) }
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
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Headline("RELAY  /  OPEN SOURCE", "Каталог", "Android-програми з GitHub і GitLab.") {
                FilledTonalIconButton(onClick = add, modifier = Modifier.size(48.dp)) { RelayGlyph(Glyph.PLUS, "Додати репозиторій за URL") }
            }
        }
        item {
            OutlinedTextField(
                s.query, a.onQuery, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("Назва або репозиторій") },
                placeholder = { Text("Наприклад, LocalSend") },
                leadingIcon = { RelayGlyph(Glyph.SEARCH) },
                trailingIcon = {
                    if (s.query.isNotEmpty()) Row {
                        IconButton(onClick = { a.onQuery("") }) { RelayGlyph(Glyph.CLOSE, "Очистити пошук") }
                        IconButton(onClick = launchSearch, enabled = text.length >= 2) { RelayGlyph(Glyph.SEARCH, "Шукати зараз") }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (text.length >= 2) launchSearch() }),
                shape = RoundedCornerShape(24.dp),
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Source.entries.forEach { source ->
                    FilterChip(source in s.sources, { a.onSource(source, source !in s.sources) }, { Text(source.display()) },
                        leadingIcon = { RelayGlyph(if(source in s.sources) Glyph.CHECK else Glyph.GIT, size = 17) })
                }
            }
        }
        if(s.searching || queued) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        s.searchError?.let { error ->
            item { Notice(Glyph.ERROR, "Пошук не завершився", error, "Спробувати ще", a.onSearch) }
        }
        if (s.query.isBlank()) {
            item { MarketHero({ a.onQuery("LocalSend") }) }
            item { SectionTitle("Спробуй пошукати") }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.fillMaxWidth()) {
                    recent.forEach { q ->
                        SuggestionChip(onClick = { a.onQuery(q) }, label = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            modifier = Modifier.weight(1f))
                    }
                }
            }
            if(s.results.isNotEmpty()) {
                item { SectionTitle("Варто спробувати") }
                items(s.results, key = { it.ref.source.name + ':' + it.ref.path }) { repo ->
                    RepoCard(repo, s.iconStyle, s.tracked.any { it.repo.ref == repo.ref }, onClick = { a.onOpen(repo) })
                }
            }
            item {
                Notice(Glyph.GIT, "Знаєш точне посилання?", "Додай репозиторій напряму, навіть якщо його немає серед результатів.", "Додати за URL", add)
            }
        } else if (text.length == 1) {
            item { Notice(Glyph.SEARCH, "Почни з двох символів", "Каталог автоматично перевірить вибрані джерела.") }
        } else if (!queued && s.results.isNotEmpty()) {
            item { SectionTitle("Результати · "+s.results.size) }
            if (wide) {
                items(s.results.chunked(2)) { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        pair.forEach { repo ->
                            Box(Modifier.weight(1f)) { RepoCard(repo, s.iconStyle, s.tracked.any { it.repo.ref == repo.ref }, onClick = { a.onOpen(repo) }) }
                        }
                        if(pair.size==1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                items(s.results, key = { it.ref.source.name + ':' + it.ref.path }) { repo ->
                    RepoCard(repo, s.iconStyle, s.tracked.any { it.repo.ref == repo.ref }, onClick = { a.onOpen(repo) })
                }
            }
            item { Text("Не кожен репозиторій публікує APK. Перевіряй вкладення на сторінці релізу.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        } else if(!queued && !s.searching && s.searchError == null) {
            item {
                if(s.sources.isEmpty()) Notice(Glyph.GIT,"Джерела вимкнено","Увімкни GitHub або GitLab, щоб почати пошук.")
                else Notice(Glyph.SEARCH,"Нічого не знайдено","Спробуй назву проєкту або введи власника й репозиторій.")
            }
        }
    }
}

@Composable
private fun MarketHero(go: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = RoundedCornerShape(30.dp), modifier = Modifier.fillMaxWidth()) {
        Box {
            MovingLines(Modifier.matchParentSize())
            Column(Modifier.padding(horizontal = 22.dp, vertical = 21.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("ПРЯМО З РЕПОЗИТОРІЮ", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.9.sp), fontWeight = FontWeight.Bold)
                Text("Вільні програми.\nСвіжі релізи.", style = MaterialTheme.typography.headlineLarge)
                Text("Знайди проєкт, додай його до списку й стеж за новими версіями.", modifier = Modifier.widthIn(max = 250.dp),
                    style = MaterialTheme.typography.bodyMedium)
                Button(go) { Text("Знайти LocalSend"); Spacer(Modifier.width(8.dp)); RelayGlyph(Glyph.RIGHT, size = 17) }
            }
        }
    }
}

@Composable
private fun MovingLines(modifier: Modifier) {
    val tonal = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val x = size.width
        val y = size.height
        for (i in 0 until 35) {
            val t = i/35f
            val p = Path().apply {
                moveTo(x*.98f+t*x*.2f,-y*.1f)
                cubicTo(x*.54f+t*x*.31f,y*.3f,x*1.18f+t*x*.09f,y*.8f,x*.42f+t*x*.59f,y*1.13f)
            }
            drawPath(p,tonal.copy(alpha = .12f+t*.19f),style=Stroke(1.0.dp.toPx(),cap=StrokeCap.Round))
        }
        for (i in 0 until 12) {
            val a = i*.6f
            drawCircle(tonal.copy(alpha=.19f),1.65.dp.toPx(),Offset(x*(.86f+cos(a)*.12f),y*(.22f+sin(a)*.19f)))
        }
    }
}

@Composable
internal fun SectionTitle(title: String, suffix: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        suffix?.invoke()
    }
}

@Composable
internal fun Notice(glyph: Glyph, title: String, text: String, button: String? = null, click: () -> Unit = {}) {
    val c=MaterialTheme.colorScheme
    Surface(color = c.surfaceContainerLow, shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            RelayGlyph(glyph, color = c.primary, size = 25)
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
            button?.let { TextButton(click) { Text(it) } }
        }
    }
}

@Composable
internal fun RepoCard(repo: Repo, iconStyle: RelayIconStyle, tracking: Boolean, onClick: () -> Unit) {
    val c=MaterialTheme.colorScheme
    Surface(onClick = onClick, color = c.surfaceContainerLow, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            RepoIcon(repo, iconStyle)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(repo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(repo.ref.source.display()+" · "+repo.ref.path, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (repo.description.orEmpty().isNotBlank()) Text(repo.description.orEmpty(), maxLines = 2,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                if (tracking) Text("Відстежується", color = c.primary, style = MaterialTheme.typography.labelSmall)
            }
            RelayGlyph(Glyph.RIGHT, size = 18, color = c.onSurfaceVariant)
        }
    }
}

@Composable
internal fun RepoIcon(repo: Repo, style: RelayIconStyle, big: Boolean = false) {
    val c=MaterialTheme.colorScheme
    val pl = when ((repo.ref.path.hashCode() and Int.MAX_VALUE) % 3) {
        0 -> c.primaryContainer to c.onPrimaryContainer
        1 -> c.secondaryContainer to c.onSecondaryContainer
        else -> c.tertiaryContainer to c.onTertiaryContainer
    }
    val shape = RoundedCornerShape(if(big) 25.dp else 17.dp)
    val outline = style == RelayIconStyle.OUTLINE
    Box(Modifier.size(if(big) 74.dp else 53.dp).clip(shape).background(if(outline) Color.Transparent else pl.first)
        .then(if(outline) Modifier.border(1.dp,c.outlineVariant,shape) else Modifier),
        contentAlignment = Alignment.Center) {
        Text(repo.name.take(2).uppercase(), style = if(big) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
            color = if(outline) c.primary else pl.second, fontWeight = FontWeight.Bold)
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
    AlertDialog(onDismissRequest = onDismiss, icon = { RelayGlyph(Glyph.PLUS) }, title = { Text("Додати репозиторій") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Встав HTTPS-посилання на публічний репозиторій GitHub або GitLab.")
                OutlinedTextField(url, { url = it }, label = { Text("Посилання на репозиторій") }, singleLine = true,
                    supportingText = { if(url.isNotBlank()&&!valid) Text("Приклад: https://github.com/localsend/localsend") },
                    isError = url.isNotBlank() && !valid, keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth())
            }
        }, confirmButton = { Button({ submit(url.trim()) }, enabled=valid&&!busy) { Text("Додати") } },
        dismissButton = { TextButton(onDismiss) { Text("Скасувати") } })
}
