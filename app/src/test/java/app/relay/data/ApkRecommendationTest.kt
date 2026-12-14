package app.relay.data

import org.junit.Assert.*
import org.junit.Test

class ApkRecommendationTest {
    private val arm = listOf("arm64-v8a", "armeabi-v7a")
    private fun apk(name: String, size: Long? = null) =
        ApkAsset(name, "https://github.com/owner/repo/releases/download/v1/$name", size)

    @Test fun chooseUpstreamExactArchitectureBeforeUniversalAndSpecialized() {
        val files = listOf(
            apk("app-arm64-v8a-fdroid-release.apk"),
            apk("app-arm64-debug.apk"),
            apk("app-huawei-arm64-v8a.apk"),
            apk("app-release-x86_64.apk"),
            apk("app-universal-release.apk"),
            apk("app-arm64-v8a-release.apk"),
        )
        assertEquals(files.last(), recommendedApk(files, arm))
    }

    @Test fun preferUniversalWhenNamedArchitectureCannotRun() {
        val files = listOf(apk("app-release-x86_64.apk"), apk("app-universal.apk"))
        assertEquals(files.last(), recommendedApk(files, arm))
        assertNull(recommendedApk(files.take(1), arm))
        assertNull(recommendedApk(listOf(apk("foo-x86.64.apk")), listOf("x86")))
        assertNull(recommendedApk(listOf(apk("foo-riscv64.apk")), arm))
    }

    @Test fun rejectSplitUnsafeAndUnverifiedAlternateDefaults() {
        assertNull(recommendedApk(listOf(
            apk("split_config-arm64.apk"), apk("config.arm64.apk"), apk("base.apk"), apk("app-debug.apk"),
            apk("app-unsigned.apk"), apk("app-samsung.apk"), apk("app-android-tv.apk"),
            apk("app-too-large.apk", 300L * 1024 * 1024),
            ApkAsset("app-release.apk", "http://github.com/owner/repo/a.apk"),
        ), arm))
        assertNull(recommendedApk(listOf(apk("first-release.apk"), apk("second-release.apk")), arm))
    }

    @Test fun aSoleFdroidProductionFileCanBeRecommended() {
        val f = apk("app-fdroid-arm64-v8a-release.apk")
        val upstream = apk("app-universal-release.apk")
        assertEquals(f, recommendedApk(listOf(f), arm))
        assertEquals(upstream, recommendedApk(listOf(f, upstream), arm))
        assertNull(recommendedApk(listOf(f, upstream), arm, installedFlavorUnknown = true))
    }

    @Test fun retainKnownFlavorWithoutSwitchingDistributionSilently() {
        val remembered = apkFlavor("app-v1.2.0-arm64-v8a-fdroid-release.apk")!!
        val regular = apk("app-v1.3.0-arm64-v8a-release.apk")
        val matching = apk("app-v1.3.0-aarch64-fdroid-release.apk")
        assertEquals(matching, recommendedApk(listOf(regular, matching), arm, remembered))
        assertNull(recommendedApk(listOf(regular), arm, remembered))
        assertNull(recommendedApk(listOf(matching), listOf("x86_64"), remembered))
    }
}
