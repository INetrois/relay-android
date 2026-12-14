package app.relay.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.relay.data.ApkAsset
import app.relay.data.Source
import kotlin.math.roundToInt

@Composable
internal fun Library(modifier: Modifier, s: RelayUiState, a: RelayActions, add: () -> Unit, discover: () -> Unit) {
    var onlyUpdates by rememberSaveable { mutableStateOf(false) }
    val pending = s.tracked.count { it.updateAvailable }
    val c = MaterialTheme.colorScheme
    val list = if(onlyUpdates) s.tracked.filter { it.updateAvailable } else s.tracked
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Headline("Мої програми") {
                FilledTonalIconButton(add, Modifier.size(48.dp)) { RelayGlyph(Glyph.PLUS, "Додати репозиторій") }
            }
        }
        if (s.tracked.isNotEmpty()) {
            item {
                Surface(shape = RoundedCornerShape(22.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Row(Modifier.heightIn(min = 67.dp).padding(start = 16.dp,end = 10.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            RelayGlyph(Glyph.UPDATE, color=c.primary, size = 23)
                            Column(Modifier.weight(1f)) {
                                Text("Оновлення", style = MaterialTheme.typography.titleSmall)
                                AnimatedContent(s.checking, transitionSpec = { fadeIn(tween(145)).togetherWith(fadeOut(tween(100))) },
                                    label = "Release check status") { checking ->
                                    Text(if(checking) "Перевіряємо…" else if(pending > 0) "Доступно: "+pending else "Перевірка релізів",
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                                }
                            }
                            FilledTonalButton(a.onRefresh, enabled = !s.checking, contentPadding = PaddingValues(horizontal = 12.dp)) {
                                Text("Перевірити")
                            }
                        }
                        AnimatedVisibility(s.checking, enter = fadeIn(), exit = fadeOut()) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical=3.dp)) {
                    FilterChip(!onlyUpdates, { onlyUpdates = false }, { Text("Усі") })
                    FilterChip(onlyUpdates, { onlyUpdates = true }, { Text("Оновлення") })
                }
            }
        }
        if (list.isEmpty()) {
            item {
                if(onlyUpdates && s.tracked.isNotEmpty()) Notice(Glyph.CHECK,"Нових версій немає")
                else Notice(Glyph.BOX,"Список порожній","Відстежуй програми з каталогу або додай репозиторій за посиланням.","Відкрити каталог",discover)
            }
        } else {
            itemsIndexed(list, key = { _, it -> it.repo.ref.source.name + ':' + it.repo.ref.path }) { index, row ->
                val repo = row.repo
                Surface(onClick = { a.onOpen(repo) }, color = c.surfaceContainerLow, shape = roundedRow(index,list.size), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.heightIn(min = 74.dp).padding(horizontal = 14.dp,vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RepoArtwork(repo, Modifier.size(48.dp), packageName = row.packageName)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(repo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val label = when {
                                row.checking -> "Перевіряємо…"
                                row.updateAvailable && row.latest != null && row.installedVersion != null -> row.installedVersion+" → "+row.latest.tag
                                row.updateAvailable && row.latest != null -> "Новий реліз · "+row.latest.tag
                                row.installedVersion != null -> "Встановлено · "+row.installedVersion
                                row.latest?.assets?.isEmpty() == true -> "Реліз без APK"
                                row.latest != null -> row.latest.tag
                                row.checked && row.error == null -> "Без релізу"
                                else -> "Відстежується"
                            }
                            Text(label, style = MaterialTheme.typography.bodySmall, color = if(row.updateAvailable) c.primary else c.onSurfaceVariant)
                            row.authorOverride?.takeIf { it.isNotBlank() }?.let {
                                Text("Автор: "+it, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            row.error?.let { Text(it, color = c.error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        RelayGlyph(if(row.updateAvailable) Glyph.UPDATE else Glyph.RIGHT, color = if(row.updateAvailable)c.primary else c.onSurfaceVariant, size = 18,
                            label = if(row.updateAvailable) "Доступне оновлення" else null)
                    }
                }
            }
        }
    }
}

private enum class ReleaseAction { CURRENT, DOWNLOAD, UPDATE, NONE }

@Composable
internal fun Detail(modifier: Modifier, s: RelayUiState, a: RelayActions) {
    val d = s.detail ?: return
    val r = d.repo
    val c = MaterialTheme.colorScheme
    val rel = d.release
    val installed = d.installedVersion
    val tracking = s.tracked.firstOrNull { it.repo.ref == r.ref }
    val preferred = d.recommended
    val displayUpdate = installed != null && tracking?.updateAvailable == true
    val knownCurrent = !d.busy && installed != null && tracking?.checked == true &&
        rel?.assets?.isNotEmpty() == true && tracking.latest?.tag == rel.tag && !tracking.updateAvailable
    val action = when {
        knownCurrent -> ReleaseAction.CURRENT
        preferred == null -> ReleaseAction.NONE
        displayUpdate -> ReleaseAction.UPDATE
        else -> ReleaseAction.DOWNLOAD
    }
    var choosing by rememberSaveable(r.ref.path, r.ref.source.name) { mutableStateOf(false) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth().heightIn(min = 50.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                IconButton(a.onClose) { RelayGlyph(Glyph.BACK, "Назад") }
                TextButton({ a.onOpenSource(r) }) { Text(r.ref.source.display()); Spacer(Modifier.width(6.dp)); RelayGlyph(Glyph.OPEN, size = 17) }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(15.dp), verticalAlignment = Alignment.CenterVertically) {
                RepoArtwork(r, Modifier.size(72.dp), packageName = tracking?.packageName)
                Column(Modifier.weight(1f),verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(r.name, style = MaterialTheme.typography.headlineSmall)
                    Text(r.ref.path, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                }
            }
        }
        if (r.description.isNotBlank()) {
            item { Text(r.description, style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                AnimatedContent(action, modifier = Modifier.fillMaxWidth(),
                    transitionSpec = { fadeIn(tween(160)).togetherWith(fadeOut(tween(105))) },
                    label = "Recommended download action") { active ->
                    when(active) {
                        ReleaseAction.CURRENT -> Surface(color = c.secondaryContainer, contentColor = c.onSecondaryContainer, shape = CircleShape) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RelayGlyph(Glyph.CHECK, size = 16)
                                Text("Оновлень не знайдено", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        ReleaseAction.DOWNLOAD, ReleaseAction.UPDATE ->
                            Button({ preferred?.let { a.onInstall(r,it) } }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                                shape = CircleShape, enabled = !d.busy && preferred != null) {
                                RelayGlyph(if (active == ReleaseAction.UPDATE) Glyph.UPDATE else Glyph.DOWN, size = 19)
                                Spacer(Modifier.width(8.dp))
                                Text(if (active == ReleaseAction.UPDATE) "Оновити" else "Завантажити")
                            }
                        ReleaseAction.NONE -> Spacer(Modifier.height(0.dp))
                    }
                }
                SettingsGroup {
                    SettingSwitch(Glyph.CLOCK, "Відстежувати", null, d.tracked) { a.onToggleTrack(r) }
                    if (rel?.assets?.isNotEmpty() == true) {
                        SettingDivider()
                        SettingLink(Glyph.BOX,"Вибрати APK", if (preferred == null) "Варіант не вибрано автоматично" else null) { choosing = true }
                    }
                }
            }
        }
        item(key = "releaseProgress") {
            AnimatedVisibility(d.busy, enter = fadeIn(tween(135)), exit = fadeOut(tween(100))) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        item(key = "author") {
            SectionTitle("Про програму")
            AuthorSection(d) { a.onSaveAuthor(r, it) }
        }
        d.error?.let { message -> item { Notice(Glyph.ERROR,"Не вдалося отримати реліз",message,"Повторити") { a.onOpen(r) } } }
        if (rel != null) {
            item {
                SectionTitle("Останній реліз")
                SettingsGroup {
                    Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        RelayGlyph(Glyph.UPDATE, color = c.primary, size = 21)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(rel.tag, style = MaterialTheme.typography.titleMedium)
                            if (rel.prerelease) Text("Передреліз", style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
                        }
                        if (installed != null) Text("На пристрої: "+installed, style = MaterialTheme.typography.labelSmall, color = c.onSurfaceVariant,
                            modifier = Modifier.widthIn(max=120.dp))
                    }
                    if (rel.assets.isEmpty() || rel.notes.isNotBlank()) {
                        SettingDivider()
                        Text(if(rel.assets.isEmpty()) "До релізу не додали APK." else rel.notes.take(1800),
                            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines=14,
                            overflow=TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal=15.dp,vertical=13.dp))
                    }
                }
            }
        } else if(!d.busy && d.error==null) {
            item { Notice(Glyph.BOX,"Релізів немає") }
        }
    }
    if (choosing && rel != null && rel.assets.isNotEmpty()) {
        ApkPicker(rel.assets.distinctBy { it.url }, preferred, { choosing = false }, chosen = {
            choosing = false
            a.onInstall(r,it)
        })
    }
}

@Composable
private fun AuthorSection(d: RepoDetailUi, save: (String?) -> Unit) {
    val c = MaterialTheme.colorScheme
    val current = d.authorOverride.orEmpty()
    val owner = d.repo.ref.path.substringBeforeLast('/', missingDelimiterValue = "")
    var expanded by rememberSaveable(d.repo.ref.source.name, d.repo.ref.path) { mutableStateOf(false) }
    var draft by rememberSaveable(d.repo.ref.source.name, d.repo.ref.path) { mutableStateOf(current) }
    val focus = LocalFocusManager.current
    val rotation by animateFloatAsState(if(expanded)90f else 0f, tween(155), label = "Author disclosure")
    val count = draft.trim().run { codePointCount(0, length) }
    val valid = count <= 64
    val changed = draft.trim() != current
    val commit = {
        if (valid && changed) {
            save(draft.takeUnless { it.isBlank() })
            focus.clearFocus()
            expanded = false
        }
    }
    SettingsGroup {
        Row(Modifier.fillMaxWidth().semantics { stateDescription = if(expanded) "Розгорнуто" else "Згорнуто" }
            .clickable(role = Role.Button, onClickLabel = if(expanded) "Згорнути поле автора" else "Розгорнути поле автора") {
                if(expanded) focus.clearFocus() else draft = current
                expanded = !expanded
            }.heightIn(min = 58.dp).padding(horizontal = 15.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(13.dp), verticalAlignment = Alignment.CenterVertically) {
            RelayGlyph(Glyph.INFO, color = c.onSurfaceVariant, size = 20)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Автор", style = MaterialTheme.typography.titleSmall)
                Text(if(current.isBlank()) "Необов’язково" else current+" · локально", style = MaterialTheme.typography.bodySmall,
                    color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            RelayGlyph(Glyph.RIGHT, color = c.onSurfaceVariant, modifier = Modifier.rotate(rotation), size = 16)
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(190), expandFrom = Alignment.Top) + fadeIn(tween(150, delayMillis = 30)),
            exit = shrinkVertically(tween(155), shrinkTowards = Alignment.Top) + fadeOut(tween(100)),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 15.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                OutlinedTextField(
                    value = draft, onValueChange = { draft = it }, label = { Text("Ім’я або команда") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, isError = !valid,
                    supportingText = {
                        Text(if(valid) "Лише в Relay · $count/64" else "Щонайбільше 64 символи · $count/64")
                    }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { commit() }),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ draft = "" }, enabled = draft.isNotEmpty()) { Text("Очистити") }
                    Spacer(Modifier.width(7.dp))
                    FilledTonalButton(commit, enabled = valid && changed, shape = CircleShape) { Text("Зберегти") }
                }
            }
        }
        if(owner.isNotBlank()) {
            SettingDivider()
            Row(Modifier.fillMaxWidth().heightIn(min = 57.dp).padding(horizontal = 15.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                RelayGlyph(Glyph.GIT, color = c.onSurfaceVariant, size = 20)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Власник джерела", style = MaterialTheme.typography.titleSmall)
                    Text(owner, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ApkPicker(assets: List<ApkAsset>, preferred: ApkAsset?, dismiss: () -> Unit, chosen: (ApkAsset) -> Unit) {
    val c = MaterialTheme.colorScheme
    var selectedUrl by rememberSaveable { mutableStateOf(preferred?.url) }
    val selected = assets.firstOrNull { it.url == selectedUrl }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Вибрати APK") },
        text = {
            LazyColumn(Modifier.heightIn(max=360.dp).selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(assets, key = { it.url }) { asset ->
                    val checked = asset.url == selectedUrl
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if(checked)c.secondaryContainer else c.surfaceContainerLow)
                        .selectable(checked, role = Role.RadioButton) { selectedUrl = asset.url }
                        .heightIn(min=56.dp).padding(horizontal=8.dp,vertical=8.dp),
                        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        RadioButton(checked,onClick=null)
                        Column(Modifier.weight(1f)) {
                            Text(asset.name, style=MaterialTheme.typography.bodyMedium, maxLines=3, overflow=TextOverflow.Ellipsis)
                            val bytes = asset.size?.takeIf { it > 0 }?.let(::byteLabel)
                            val supporting = listOfNotNull(if(asset.url==preferred?.url) "Рекомендовано" else null,bytes).joinToString(" · ")
                            if(supporting.isNotBlank()) Text(supporting, style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { Button({ selected?.let(chosen) }, enabled = selected != null) { Text("Завантажити") } },
        dismissButton = { TextButton(dismiss) { Text("Скасувати") } },
    )
}

private fun byteLabel(n: Long): String = when {
    n >= 1024L*1024L -> ((n/(1024.0*1024.0)*10).roundToInt()/10.0).toString().replace('.',',')+" МБ"
    n >= 1024 -> (n/1024).toString()+" КБ"
    else -> n.toString()+" Б"
}

private enum class SettingsChoice { THEME, COLORS, ICONS }
private val themeLabels = mapOf(RelayThemeMode.SYSTEM to "Як у системі", RelayThemeMode.LIGHT to "Світла", RelayThemeMode.DARK to "Темна")
private val accentLabels = mapOf(
    RelayAccent.VIOLET to "Ірис", RelayAccent.MOSS to "Мох", RelayAccent.CORAL to "Корал", RelayAccent.BLUE to "Небо",
    RelayAccent.TEAL to "Бірюза", RelayAccent.AMBER to "Бурштин", RelayAccent.ROSE to "Троянда", RelayAccent.SLATE to "Графіт",
)
private val iconLabels = mapOf(RelayIconStyle.TONAL to "Тональні", RelayIconStyle.OUTLINE to "Контурні")

@Composable
internal fun Settings(modifier: Modifier, s: RelayUiState, a: RelayActions, add: () -> Unit) {
    var choosing by rememberSaveable { mutableStateOf<SettingsChoice?>(null) }
    val c = MaterialTheme.colorScheme
    val canUseWallpaper = android.os.Build.VERSION.SDK_INT>=31
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal=18.dp,vertical=12.dp), verticalArrangement=Arrangement.spacedBy(7.dp)) {
        item { Headline("Налаштування") }
        item { SectionTitle("Джерела") }
        item {
            SettingsGroup {
                Source.entries.forEachIndexed { index, source ->
                    if(index>0) SettingDivider()
                    SettingSwitch(Glyph.GIT,source.display(),null,source in s.sources) { a.onSource(source,it) }
                }
            }
        }
        item { SectionTitle("Бібліотека") }
        item {
            SettingsGroup {
                SettingLink(Glyph.PLUS,"Додати репозиторій","Одразу відстежувати нові релізи",add)
                SettingDivider()
                SettingLink(Glyph.DOWN,"Імпортувати з Obtainium","Експорт JSON · GitHub і GitLab",a.onImport)
            }
        }
        item { SectionTitle("Оновлення") }
        item {
            SettingsGroup {
                SettingSwitch(Glyph.CLOCK,"Перевіряти автоматично","Шукати релізи у фоновому режимі",s.autoCheck,onChange=a.onAutoCheck)
                SettingDivider()
                SettingSwitch(Glyph.WIFI,"Лише безлімітна мережа",null,s.onlyWifi,enabled=s.autoCheck,onChange=a.onOnlyWifi)
            }
        }
        item { SectionTitle("Вигляд") }
        item {
            SettingsGroup {
                SettingLink(Glyph.SETTINGS,"Тема",themeLabels.getValue(s.theme)) { choosing = SettingsChoice.THEME }
                SettingDivider()
                SettingLink(Glyph.PALETTE,"Акцент",if(canUseWallpaper && s.dynamicColor) "Кольори шпалер" else accentLabels.getValue(s.accent)) { choosing = SettingsChoice.COLORS }
                SettingDivider()
                SettingLink(Glyph.MARKET,"Резервні значки",iconLabels.getValue(s.iconStyle)) { choosing = SettingsChoice.ICONS }
            }
        }
        item {
            Text("Власні сервери поки не підтримуються.", color=c.onSurfaceVariant, style=MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal=4.dp,vertical=7.dp))
        }
    }
    when(choosing) {
        SettingsChoice.THEME -> RadioSettings("Тема", RelayThemeMode.entries, s.theme, themeLabels, { choosing=null }) {
            a.onTheme(it)
            choosing=null
        }
        SettingsChoice.ICONS -> RadioSettings("Резервні значки", RelayIconStyle.entries, s.iconStyle, iconLabels, { choosing=null },
            "Лише для програм, для яких не знайшли оригінальний значок.") {
            a.onIconStyle(it)
            choosing=null
        }
        SettingsChoice.COLORS -> AlertDialog(onDismissRequest = { choosing=null }, title = { Text("Акцент") }, text = {
            SettingsGroup {
                if(canUseWallpaper) {
                    SettingSwitch(Glyph.PALETTE,"Кольори шпалер",null,s.dynamicColor,onChange=a.onDynamic)
                    SettingDivider()
                }
                Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp).selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    RelayAccent.entries.chunked(4).forEach { colors ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            colors.forEach { color ->
                                val picked = s.accent == color && (!canUseWallpaper || !s.dynamicColor)
                                AccentOption(color, picked, Modifier.weight(1f)) {
                                    if(s.dynamicColor && canUseWallpaper) a.onDynamic(false)
                                    a.onAccent(color)
                                }
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ choosing=null }) { Text("Готово") } })
        null -> Unit
    }
}

@Composable
private fun AccentOption(accent: RelayAccent, picked: Boolean, modifier: Modifier, select: () -> Unit) {
    val c=MaterialTheme.colorScheme
    val bg by animateColorAsState(if(picked)c.secondaryContainer else Color.Transparent, tween(175), label = "Accent selection")
    val ring by animateColorAsState(if(picked)c.onSecondaryContainer else Color.Transparent, tween(175), label = "Accent ring")
    Column(modifier.clip(RoundedCornerShape(15.dp)).background(bg)
        .selectable(picked, role = Role.RadioButton, onClick = select).heightIn(min = 62.dp).padding(horizontal = 1.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(34.dp).border(1.75.dp, ring, CircleShape).padding(4.dp).clip(CircleShape).background(accentSwatch(accent)),
            contentAlignment = Alignment.Center) {
            if(picked) RelayGlyph(Glyph.CHECK, color = Color.White, size = 13)
        }
        Text(accentLabels.getValue(accent), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun <T> RadioSettings(title: String, items: List<T>, active: T, labels: Map<T,String>, dismiss: () -> Unit,
    description: String? = null, choose: (T) -> Unit) {
    val c = MaterialTheme.colorScheme
    AlertDialog(onDismissRequest=dismiss,title={Text(title)}, text={
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            description?.let { Text(it) }
            SettingsGroup {
                Column(Modifier.selectableGroup()) {
                    items.forEachIndexed { index, item ->
                        if(index>0) SettingDivider()
                        val checked = active == item
                        Row(Modifier.fillMaxWidth().selectable(checked,role=Role.RadioButton){ choose(item) }
                            .heightIn(min=54.dp).padding(horizontal=13.dp),
                            horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
                            RadioButton(checked,onClick=null)
                            Text(labels.getValue(item),color=c.onSurface,style=MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
        }
    }, confirmButton={TextButton(dismiss){Text("Закрити")}})
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(color=MaterialTheme.colorScheme.surfaceContainerLow,shape=RoundedCornerShape(22.dp),modifier=Modifier.fillMaxWidth()) {
        Column(content=content)
    }
}

@Composable
private fun SettingDivider() = HorizontalDivider(Modifier.padding(start=48.dp,end=13.dp),color=MaterialTheme.colorScheme.surfaceContainerHighest)

@Composable
private fun SettingSwitch(g: Glyph, title: String, text: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled=enabled, role=Role.Switch, onValueChange=onChange)
        .heightIn(min=57.dp).padding(horizontal=15.dp,vertical=9.dp), horizontalArrangement=Arrangement.spacedBy(13.dp),verticalAlignment=Alignment.CenterVertically) {
        RelayGlyph(g,color=c.onSurfaceVariant.copy(alpha=if(enabled)1f else .5f),size=20)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=MaterialTheme.typography.titleSmall,color=if(enabled)c.onSurface else c.onSurfaceVariant)
            text?.let { Text(it,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant) }
        }
        Switch(checked,onCheckedChange=null,enabled=enabled)
    }
}

@Composable
private fun SettingLink(g: Glyph, title: String, sub: String?, go: () -> Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=go).heightIn(min=57.dp).padding(horizontal=15.dp,vertical=9.dp),
        horizontalArrangement=Arrangement.spacedBy(13.dp), verticalAlignment=Alignment.CenterVertically) {
        RelayGlyph(g,color=c.onSurfaceVariant,size=20)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=MaterialTheme.typography.titleSmall)
            sub?.let { Text(it,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant) }
        }
        RelayGlyph(Glyph.RIGHT,color=c.onSurfaceVariant,size=16)
    }
}
