package app.relay.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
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
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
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
                            Text(if(s.checking) "Перевіряємо релізи…" else if(pending>0) "Оновлень: "+pending else "Оновлення",
                                modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            TextButton(a.onRefresh, enabled = !s.checking) { Text("Перевірити") }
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
                if (knownCurrent) {
                    Text("Оновлень не знайдено", style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 5.dp))
                } else if (preferred != null) {
                    Button({ a.onInstall(r,preferred) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !d.busy) {
                        Text(if (displayUpdate) "Оновити" else "Завантажити")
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
        if (d.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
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
private val accentLabels = mapOf(RelayAccent.VIOLET to "Ірис", RelayAccent.MOSS to "Мох", RelayAccent.CORAL to "Корал", RelayAccent.BLUE to "Небо")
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
                Row(Modifier.fillMaxWidth().padding(horizontal=6.dp,vertical=6.dp).selectableGroup(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    RelayAccent.entries.forEach { color ->
                        val picked = s.accent == color && (!canUseWallpaper || !s.dynamicColor)
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(13.dp)).selectable(picked,role=Role.RadioButton) {
                            if(s.dynamicColor && canUseWallpaper) a.onDynamic(false)
                            a.onAccent(color)
                        }.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                            Box(Modifier.size(26.dp).clip(CircleShape).background(accentSwatch(color)),contentAlignment=Alignment.Center) {
                                if(picked) RelayGlyph(Glyph.CHECK,color=androidx.compose.ui.graphics.Color.White,size=13)
                            }
                            Text(accentLabels.getValue(color),style=MaterialTheme.typography.labelSmall,maxLines=1)
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ choosing=null }) { Text("Готово") } })
        null -> Unit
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
