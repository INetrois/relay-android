package app.relay.ui

import app.relay.data.ApkAsset
import app.relay.data.AppRelease
import app.relay.data.Repo
import app.relay.data.Source

enum class RelayThemeMode { SYSTEM, LIGHT, DARK }
enum class RelayAccent { VIOLET, MOSS, CORAL, BLUE, TEAL, AMBER, ROSE, SLATE }
enum class RelayIconStyle { TONAL, OUTLINE }

data class TrackedRepoUi(
    val repo: Repo,
    val installedVersion: String? = null,
    val latest: AppRelease? = null,
    val updateAvailable: Boolean = false,
    val packageName: String? = null,
    val error: String? = null,
    val checking: Boolean = false,
    val checked: Boolean = false,
    val authorOverride: String? = null,
)

data class RepoDetailUi(
    val repo: Repo,
    val release: AppRelease? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val tracked: Boolean = false,
    val installedVersion: String? = null,
    val recommended: ApkAsset? = null,
    val authorOverride: String? = null,
)

data class RelayUiState(
    val query: String = "",
    val sources: Set<Source> = Source.entries.toSet(),
    val results: List<Repo> = emptyList(),
    val searching: Boolean = false,
    val searchError: String? = null,
    val tracked: List<TrackedRepoUi> = emptyList(),
    val checking: Boolean = false,
    val autoCheck: Boolean = false,
    val theme: RelayThemeMode = RelayThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accent: RelayAccent = RelayAccent.VIOLET,
    val iconStyle: RelayIconStyle = RelayIconStyle.TONAL,
    val message: String? = null,
    val detail: RepoDetailUi? = null,
    val adding: Boolean = false,
    val onlyWifi: Boolean = false,
)

class RelayActions(
    val onQuery: (String) -> Unit = {},
    val onSource: (Source, Boolean) -> Unit = { _, _ -> },
    val onSearch: () -> Unit = {},
    val onOpen: (Repo) -> Unit = {},
    val onClose: () -> Unit = {},
    val onRefresh: () -> Unit = {},
    val onAutoCheck: (Boolean) -> Unit = {},
    val onToggleTrack: (Repo) -> Unit = {},
    val onInstall: (Repo, ApkAsset) -> Unit = { _, _ -> },
    val onAddUrl: (String) -> Unit = {},
    val onTheme: (RelayThemeMode) -> Unit = {},
    val onDynamic: (Boolean) -> Unit = {},
    val onAccent: (RelayAccent) -> Unit = {},
    val onIconStyle: (RelayIconStyle) -> Unit = {},
    val onDismissMessage: () -> Unit = {},
    val onOnlyWifi: (Boolean) -> Unit = {},
    val onOpenSource: (Repo) -> Unit = {},
    val onImport: () -> Unit = {},
    val onSaveAuthor: (Repo, String?) -> Unit = { _, _ -> },
)
