package app.relay.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.relay.data.ApkAsset
import app.relay.data.Source
import kotlin.math.roundToInt

@Composable
internal fun Library(modifier: Modifier, s: RelayUiState, a: RelayActions, add: () -> Unit, discover: () -> Unit) {
    var onlyUpdates by rememberSaveable { mutableStateOf(false) }
    val pending = s.tracked.count { it.updateAvailable }
    val colors = MaterialTheme.colorScheme
    val list = if(onlyUpdates) s.tracked.filter { it.updateAvailable } else s.tracked
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Headline("RELAY  /  БІБЛІОТЕКА", "Мої програми", "Відстеження, встановлені версії й оновлення.") {
                FilledTonalIconButton(add, Modifier.size(48.dp)) { RelayGlyph(Glyph.PLUS, "Додати репозиторій") }
            }
        }
        item {
            Surface(shape = RoundedCornerShape(28.dp), color = colors.tertiaryContainer, contentColor = colors.onTertiaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    RelayGlyph(Glyph.UPDATE, size = 28)
                    Text(if (pending > 0) "Доступно оновлень: "+pending else "Оновлення", style = MaterialTheme.typography.headlineSmall)
                    Text(if (s.checking) "Порівнюємо релізи відстежуваних проєктів…" else "Перевір версії з підключених джерел.", style = MaterialTheme.typography.bodyMedium)
                    if (s.checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Button(onClick = a.onRefresh, enabled = !s.checking && s.tracked.isNotEmpty()) {
                        RelayGlyph(Glyph.UPDATE, size = 17); Spacer(Modifier.width(8.dp)); Text("Перевірити")
                    }
                }
            }
        }
        if(s.tracked.isNotEmpty()) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!onlyUpdates, { onlyUpdates = false }, { Text("Усі · "+s.tracked.size) })
                    FilterChip(onlyUpdates, { onlyUpdates = true }, { Text("Оновлення · "+pending) })
                }
            }
        }
        if (list.isEmpty()) {
            item {
                if(onlyUpdates && s.tracked.isNotEmpty()) Notice(Glyph.CHECK,"Оновлень немає","Відомих оновлень для відстежуваних застосунків не знайдено.")
                else Notice(Glyph.BOX,"Тут поки порожньо","Знайди програму в каталозі або додай репозиторій за прямим посиланням.","Знайти програму",discover)
            }
        } else {
            items(list, key = { it.repo.ref.source.name + ':' + it.repo.ref.path }) { row ->
                val repo = row.repo
                Surface(onClick = { a.onOpen(repo) }, color = colors.surfaceContainerLow, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        RepoIcon(repo, s.iconStyle)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(repo.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(repo.ref.source.display()+" · "+repo.ref.path, maxLines=1, overflow=TextOverflow.Ellipsis,
                                style=MaterialTheme.typography.bodySmall, color=colors.onSurfaceVariant)
                            val label = when {
                                row.updateAvailable && row.latest != null -> (row.installedVersion ?: "Відстежено")+" → "+row.latest.tag
                                row.installedVersion != null -> "Встановлено · "+row.installedVersion
                                row.latest?.assets?.isEmpty() == true -> "Реліз без APK"
                                row.latest != null -> "Відстежується · "+row.latest.tag
                                else -> "Відстежується · ще не перевірено"
                            }
                            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                            row.error?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        }
                        RelayGlyph(if(row.updateAvailable) Glyph.DOWN else Glyph.RIGHT, color = colors.primary, size = 20,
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
    var confirm by remember(r.ref) { mutableStateOf<ApkAsset?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(a.onClose, Modifier.size(48.dp)) { RelayGlyph(Glyph.BACK, "Назад") }
                TextButton({ a.onOpenSource(r) }) { Text("Репозиторій"); Spacer(Modifier.width(4.dp)); RelayGlyph(Glyph.OPEN, size = 18) }
            }
        }
        item {
            Surface(color = c.primaryContainer, contentColor = c.onPrimaryContainer, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    RepoIcon(r, s.iconStyle, big = true)
                    Text(r.name, style = MaterialTheme.typography.headlineLarge)
                    Text(r.ref.source.display()+" / "+r.ref.path, style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace))
                    if(r.description.orEmpty().isNotBlank()) Text(r.description.orEmpty(), style = MaterialTheme.typography.bodyMedium)
                    FilledTonalButton({ a.onToggleTrack(r) }) {
                        RelayGlyph(if(d.tracked) Glyph.CHECK else Glyph.PLUS, size = 18); Spacer(Modifier.width(8.dp))
                        Text(if(d.tracked) "Припинити відстеження" else "Відстежувати")
                    }
                }
            }
        }
        if (d.busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text("Завантажуємо реліз…", color=c.onSurfaceVariant, style=MaterialTheme.typography.bodySmall, modifier=Modifier.padding(top=8.dp)) }
        d.error?.let { message -> item { Notice(Glyph.ERROR,"Не вдалося одержати реліз",message,"Спробувати ще") { a.onOpen(r) } } }
        d.release?.let { rel ->
            item {
                SectionTitle("Останній реліз")
                Surface(shape = RoundedCornerShape(22.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(rel.tag+(if(rel.prerelease) " · Передреліз" else ""), style = MaterialTheme.typography.titleLarge)
                        Text("На пристрої: "+(d.installedVersion ?: "Не визначено"), style=MaterialTheme.typography.bodySmall, color=c.onSurfaceVariant)
                        if(rel.notes.orEmpty().isNotBlank()) Text(rel.notes.orEmpty().take(1800), style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant, maxLines = 14, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if(rel.assets.isEmpty()) {
                item { Notice(Glyph.BOX,"Реліз без APK","Відстежувати нові релізи можна, але цей не містить установника Android.") }
            } else {
                item { SectionTitle("Вкладення APK · "+rel.assets.size) }
                items(rel.assets, key = { it.url }) { asset ->
                    Surface(onClick = { confirm = asset }, shape = RoundedCornerShape(20.dp), color = c.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            RelayGlyph(Glyph.BOX, color = c.primary)
                            Column(Modifier.weight(1f)) {
                                Text(asset.name, style=MaterialTheme.typography.titleSmall, maxLines=2, overflow=TextOverflow.Ellipsis)
                                val bytes = asset.size?.toLong() ?: 0L
                                Text(if(bytes>0) byteLabel(bytes) else "Розмір невідомий", style=MaterialTheme.typography.bodySmall, color=c.onSurfaceVariant)
                            }
                            RelayGlyph(Glyph.DOWN, "Переглянути APK", c.primary, size=21)
                        }
                    }
                }
                item { Text("Завантажуй APK лише з репозиторіїв, яким довіряєш. Android попросить підтвердити встановлення.", style=MaterialTheme.typography.bodySmall, color=c.onSurfaceVariant) }
            }
        }
        if(d.release == null && !d.busy && d.error == null) {
            item { Notice(Glyph.BOX,"Немає відомого релізу","Ти можеш відстежувати репозиторій, щоб перевіряти його наступні релізи.") }
        }
    }
    confirm?.let { asset ->
        AlertDialog(onDismissRequest = { confirm=null }, icon = { RelayGlyph(Glyph.DOWN) }, title = { Text("Завантажити APK?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(asset.name, fontWeight=FontWeight.SemiBold)
                    Text("Джерело: "+r.ref.source.display()+" / "+r.ref.path)
                    Text("Після завантаження Android окремо попросить підтвердити встановлення або оновлення.")
                }
            },
            confirmButton = { Button({ confirm=null; a.onInstall(r,asset) }) { Text("Завантажити") } },
            dismissButton = { TextButton({ confirm=null }) { Text("Скасувати") } })
    }
}

private fun byteLabel(n: Long): String = when {
    n >= 1024L*1024L -> ((n/(1024.0*1024.0)*10).roundToInt()/10.0).toString().replace('.',',')+" МБ"
    n >= 1024 -> (n/1024).toString()+" КБ"
    else -> n.toString()+" Б"
}

private val modeLabels = mapOf(RelayThemeMode.SYSTEM to "Система", RelayThemeMode.LIGHT to "Світла", RelayThemeMode.DARK to "Темна")
private val accentLabels = mapOf(RelayAccent.VIOLET to "Ірис", RelayAccent.MOSS to "Мох", RelayAccent.CORAL to "Корал", RelayAccent.BLUE to "Небо")
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Settings(modifier: Modifier, s: RelayUiState, a: RelayActions, add: () -> Unit) {
    val c=MaterialTheme.colorScheme
    LazyColumn(modifier, contentPadding = PaddingValues(horizontal=18.dp,vertical=20.dp), verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { Headline("RELAY  /  КЕРУВАННЯ","Налаштування","Вибери джерела, кольори й умови перевірки.") }
        item { SectionTitle("Джерела пошуку") }
        item {
            SettingsGroup {
                Source.entries.forEach { source ->
                    SettingSwitch(Glyph.GIT,source.display(),"Публічні репозиторії",source in s.sources) { a.onSource(source,it) }
                }
                SettingLink(Glyph.PLUS,"Додати посилання","GitHub або GitLab", add)
                SettingLink(Glyph.DOWN,"Імпортувати з Obtainium","Вибери експортований JSON · лише GitHub і GitLab", a.onImport)
            }
        }
        item {
            Notice(Glyph.CODE,"Власні сервери","Підтримка самохостингових GitLab і сторонніх джерел ще в розробці.")
        }
        item { SectionTitle("Оновлення") }
        item {
            SettingsGroup {
                SettingSwitch(Glyph.CLOCK,"Автоматична перевірка","Шукати нові релізи у фоновому режимі",s.autoCheck,onChange=a.onAutoCheck)
                SettingSwitch(Glyph.WIFI,"Лише безлімітна мережа","Наприклад, Wi-Fi без ліміту трафіку",s.onlyWifi,enabled=s.autoCheck,onChange=a.onOnlyWifi)
            }
        }
        item { SectionTitle("Вигляд") }
        item {
            SettingsGroup {
                Column(Modifier.padding(horizontal=15.dp,vertical=12.dp)) {
                    Text("Режим теми",style=MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        RelayThemeMode.entries.forEach { mode ->
                            FilterChip(s.theme==mode,{ a.onTheme(mode) }, { Text(modeLabels.getValue(mode)) })
                        }
                    }
                }
                SettingSwitch(Glyph.PALETTE,"Кольори шпалер","Material You · Android 12 і новіші",s.dynamicColor,
                    enabled=android.os.Build.VERSION.SDK_INT >= 31,onChange=a.onDynamic)
                Column(Modifier.padding(horizontal=15.dp,vertical=12.dp)) {
                    Text("Палітра Relay",style=MaterialTheme.typography.titleMedium)
                    Text(if (s.dynamicColor && android.os.Build.VERSION.SDK_INT >= 31) "Вимкни кольори шпалер, щоб застосувати палітру." else "Акцентні кольори програми.",style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        RelayAccent.entries.forEach { accent ->
                            FilterChip(s.accent==accent,{ a.onAccent(accent) },{ Text(accentLabels.getValue(accent)) },
                                leadingIcon = { Box(Modifier.size(14.dp).clip(CircleShape).background(accentSwatch(accent))) })
                        }
                    }
                }
                Column(Modifier.padding(horizontal=15.dp,vertical=12.dp)) {
                    Text("Іконки в каталозі",style=MaterialTheme.typography.titleMedium)
                    Text("Зміна оформлення всередині Relay, не ярлика Android.",style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(7.dp)) {
                        RelayIconStyle.entries.forEach { icon ->
                            FilterChip(s.iconStyle==icon,{ a.onIconStyle(icon) },{ Text(if(icon==RelayIconStyle.TONAL) "Тональні" else "Контурні") })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(color=MaterialTheme.colorScheme.surfaceContainerLow, shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth()) {
        Column(content=content)
    }
}

@Composable
private fun SettingSwitch(g: Glyph, title: String, text: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().toggleable(checked, enabled=enabled, role=Role.Switch, onValueChange=onChange)
        .heightIn(min=68.dp).padding(horizontal=15.dp,vertical=11.dp), horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        RelayGlyph(g,color=c.primary,size=21)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            Text(text,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
        }
        Switch(checked,onCheckedChange=null,enabled=enabled)
    }
}

@Composable
private fun SettingLink(g: Glyph, title: String, sub: String, go: () -> Unit) {
    val c=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=go).heightIn(min=68.dp).padding(horizontal=15.dp,vertical=11.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp), verticalAlignment=Alignment.CenterVertically) {
        RelayGlyph(g,color=c.primary,size=21)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            Text(sub,style=MaterialTheme.typography.bodySmall,color=c.onSurfaceVariant)
        }
        RelayGlyph(Glyph.RIGHT,size=17)
    }
}
