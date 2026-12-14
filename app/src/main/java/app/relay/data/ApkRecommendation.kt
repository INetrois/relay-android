package app.relay.data

import android.os.Build
import java.net.URI
import java.util.Locale

private const val MAX_APK_BYTES = 256L * 1024L * 1024L
private val SPLIT_APK = Regex("""(?i)^(?:(?:split|config)[._-].*|base(?:[._-]master)?)\.apk$""")
private val NON_RELEASE = Regex("""(?i)(?:^|[^a-z0-9])(?:debug|unsigned|unaligned|test|testonly|instrumentation)(?=$|[^a-z0-9])""")
private val FDROID = Regex("""(?i)(?:^|[^a-z0-9])f[-_]?droid(?=$|[^a-z0-9])""")
private val SPECIALIZED = Regex("""(?i)(?:^|[^a-z0-9])(?:gplay|google[-_]play|playstore|play|huawei|hms|appgallery|amazon|fireos|fire[-_]tv|samsung|galaxy[-_]store|xiaomi|miui|honor|oppo|vivo|ouya|chromebook|quest|android[-_]tv|tv|wear|watch|foss|enterprise|minimal|legacy)(?=$|[^a-z0-9])""")
private val UNIVERSAL = Regex("""(?i)(?:^|[^a-z0-9])(?:universal|all[-_]?abi|all[-_]?arch|any[-_]?abi)(?=$|[^a-z0-9])""")
private val VERSION = Regex("""(?i)(?:^|[._-])v?[0-9]+(?:\.[0-9]+){1,5}(?=$|[._-])""")
private val APK_ARCHS = listOf(
    "arm64-v8a" to "arm64[-_.]?v8a|arm64|aarch64",
    "armeabi-v7a" to "armeabi[-_.]?v7a|armv7a?|armhf",
    "x86_64" to "x86[-_.]?64|x64|amd64",
    "x86" to "x86(?![-_.]?64)|i[3-6]86",
    "riscv64" to "riscv[-_.]?64",
    "armeabi" to "armeabi(?![-_.]?v7a)",
    "mips64" to "mips[-_.]?64",
    "mips" to "mips(?![-_.]?64)"
).map { (abi, pattern) -> abi to Regex("(?i)(?:^|(?<=[^a-z0-9]))(?:$pattern)(?=$|[^a-z0-9])") }

internal fun isSplitApkFilename(name: String): Boolean = SPLIT_APK.matches(name)

internal fun apkAbiRank(name: String, supportedAbis: List<String>): Int? {
    val detected = APK_ARCHS.filter { it.second.containsMatchIn(name) }.map { it.first }
    if (detected.isEmpty()) return if (UNIVERSAL.containsMatchIn(name)) 100 else 110
    return supportedAbis.indexOfFirst { abi -> detected.any { it.equals(abi, true) } }.takeIf { it >= 0 }
}

/** A name-only hint, never a replacement for Android archive/signature/package checks. */
fun recommendedApk(assets: List<ApkAsset>): ApkAsset? =
    recommendedApk(assets, Build.SUPPORTED_ABIS.orEmpty().toList())

/** An explicit successful flavor, if remembered, wins only when a matching candidate is available. */
fun recommendedApk(
    assets: List<ApkAsset>,
    supportedAbis: List<String>,
    installedFlavor: String? = null,
    installedFlavorUnknown: Boolean = false
): ApkAsset? {
    val candidates = assets.distinctBy { it.url }.mapNotNull { asset ->
        if (!safeCandidate(asset)) return@mapNotNull null
        val rank = apkAbiRank(asset.name, supportedAbis) ?: return@mapNotNull null
        if (installedFlavor == null && SPECIALIZED.containsMatchIn(asset.name)) return@mapNotNull null
        if (installedFlavor != null && apkFlavor(asset.name) != installedFlavor) return@mapNotNull null
        (rank + if (installedFlavor == null && FDROID.containsMatchIn(asset.name)) 1000 else 0) to asset
    }
    if (installedFlavorUnknown && installedFlavor == null && candidates.size > 1) return null
    val bestRank = candidates.minOfOrNull { it.first } ?: return null
    // No guessing when two distinct files have equally clear support.
    return candidates.filter { it.first == bestRank }.singleOrNull()?.second
}

private fun safeCandidate(asset: ApkAsset): Boolean {
    val name = asset.name
    if (!name.endsWith(".apk", true) || name.any { it == '/' || it == '\\' || it.isISOControl() } ||
        isSplitApkFilename(name) || NON_RELEASE.containsMatchIn(name) ||
        asset.size?.let { it !in 1..MAX_APK_BYTES } == true) return false
    val uri = runCatching { URI(asset.url) }.getOrNull() ?: return false
    return uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null &&
        (uri.port == -1 || uri.port == 443)
}

/** Identifies an installed variant across releases without persisting a download URL. */
internal fun apkFlavor(assetName: String): String? {
    if (!assetName.endsWith(".apk", true) || isSplitApkFilename(assetName) ||
        NON_RELEASE.containsMatchIn(assetName)) return null
    var stem = assetName.dropLast(4).lowercase(Locale.ROOT)
    for ((abi, pattern) in APK_ARCHS) {
        // An alphabetic sentinel keeps dots and dashes out of the architecture token.
        stem = pattern.replace(stem, " zabi" + abi.replace(Regex("[^a-z0-9]"), "") + " ")
    }
    stem = VERSION.replace(stem, " ")
    return stem.replace(Regex("[^a-z0-9]+"), " ").trim().take(160).takeIf { it.isNotEmpty() }
}
