package app.relay.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ApkUrlsTest {
    @Test
    fun acceptsOnlyAnExplicitGitHubReleaseAsset() {
        val url = "https://github.com/example/app/releases/download/v2/cool-app.apk"
        assertEquals(url, ApkUrls.check(ApkSource.GITHUB, url, first = true).toString())
        rejects(ApkSource.GITHUB, "https://github.com/example/app/raw/main/cool-app.apk")
        rejects(ApkSource.GITHUB, "https://github.com/example/app/releases/download/v2/manifest.json")
    }

    @Test
    fun acceptsGitHubCdnOnlyAfterTheReleaseRequest() {
        val cdn = "https://release-assets.githubusercontent.com/github-production-release-asset/42/a?sig=x"
        assertEquals(cdn, ApkUrls.check(ApkSource.GITHUB, cdn, first = false).toString())
        rejects(ApkSource.GITHUB, cdn)
        rejects(ApkSource.GITHUB, "https://raw.githubusercontent.com/example/app/a.apk", first = false)
    }

    @Test
    fun acceptsPublicGitLabReleaseAndPackageRoutes() {
        val urls = listOf(
            "https://gitlab.com/fdroid/fdroidclient/-/package_files/286373490/download",
            "https://gitlab.com/group/subgroup/app/-/releases/v2/downloads/apk/main.apk",
            "https://gitlab.com/api/v4/projects/example%2Fapp/packages/generic/app/2/main.apk",
            "https://gitlab.com/group/app/-/jobs/123/artifacts/raw/bin/main.apk",
        )
        urls.forEach { url -> assertEquals(url, ApkUrls.check(ApkSource.GITLAB, url, first = true).toString()) }
        rejects(ApkSource.GITLAB, "https://example.com/a.apk", first = false)
        rejects(ApkSource.GITLAB, "https://github.com/example/app/releases/download/v2/cool-app.apk", first = false)
    }

    @Test
    fun blocksDowngradesCredentialsAndAmbiguousUrls() {
        listOf(
            "http://github.com/org/app/releases/download/v2/a.apk",
            "https://user@github.com/org/app/releases/download/v2/a.apk",
            "https://github.com.evil.example/org/app/releases/download/v2/a.apk",
            "https://github.com:8080/org/app/releases/download/v2/a.apk",
            "https://github.com/org/app/releases/download/%2e%2e/a.apk",
            "https://github.com/org/app/releases/download/v2/x%5c.apk",
            "https://github.com/org/app/releases/download/v2/a.apk#fragment",
            "https://github.com/org/app/releases/download/v2/a.apk?secret=123",
        ).forEach { rejects(ApkSource.GITHUB, it) }
    }

    private fun rejects(source: ApkSource, url: String, first: Boolean = true) {
        assertThrows(ApkPreparationException::class.java) { ApkUrls.check(source, url, first) }
    }
}
