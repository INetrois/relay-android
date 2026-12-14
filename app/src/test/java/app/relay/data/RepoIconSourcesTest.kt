package app.relay.data

import java.net.URI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoIconSourcesTest {
    @Test
    fun officialArtworkForKnownPublicProjects() {
        val fdroidApps = mapOf("localsend/localsend" to "org.localsend.localsend_app",
            "AntennaPod/AntennaPod" to "de.danoeh.antennapod")
        fdroidApps.forEach { (repo, id) ->
            val uri = RepoIconSources.candidates(RepoRef(Source.GITHUB, repo)).first()
            assertEquals("f-droid.org", uri.host)
            assertTrue(uri.path.startsWith("/repo/" + id + "/"))
        }
        val obtainium = RepoIconSources.candidates(RepoRef(Source.GITHUB, "ImranR98/Obtainium")).first()
        assertEquals("raw.githubusercontent.com", obtainium.host)
        assertTrue(obtainium.path.endsWith("/assets/graphics/icon-512x512.png"))
        val fDroid = RepoIconSources.candidates(RepoRef(Source.GITLAB, "fdroid/fdroidclient")).first()
        assertTrue(fDroid.path.startsWith("/repo/org.fdroid.fdroid/"))
    }

    @Test
    fun generalDiscoveryUsesOnlyProviderPaths() {
        val github = RepoIconSources.candidates(RepoRef(Source.GITHUB, "myOrg/program"))
        assertEquals(2, github.size)
        assertTrue(github.all { it.host == "raw.githubusercontent.com" && it.path.startsWith("/myOrg/program/HEAD/") })
        val gitlab = RepoIconSources.candidates(RepoRef(Source.GITLAB, "my-org/projectGroup/program"))
        assertEquals(3, gitlab.size)
        assertTrue(gitlab.all { it.host == "gitlab.com" && it.path.startsWith("/my-org/projectGroup/program/-/raw/") })
    }

    @Test
    fun rejectsCredentialsQueriesWrongHostsTraversalAndNonRasterUrls() {
        listOf(
            "http://raw.githubusercontent.com/owner/repo/HEAD/a/icon.png",
            "https://user@raw.githubusercontent.com/owner/repo/HEAD/a/icon.png",
            "https://raw.githubusercontent.com/owner/repo/HEAD/a/icon.png?auth=abc",
            "https://raw.githubusercontent.com.evil.invalid/owner/repo/HEAD/a/icon.png",
            "https://raw.githubusercontent.com:8443/owner/repo/HEAD/a/icon.png",
            "https://raw.githubusercontent.com/owner/repo/HEAD/a/%2E%2E/icon.png",
            "https://raw.githubusercontent.com/owner/repo/HEAD/a/icon.svg",
            "https://avatars.githubusercontent.com/u/12345.png",
        ).forEach { assertFalse(it, RepoIconSources.safe(URI(it))) }
    }

    @Test
    fun refusesHtmlSvgAndGifEvenWhenNamedPng() {
        listOf("<!DOCTYPE html><html>", "<svg viewBox=\"0 0 100 100\">", "GIF89a123456789").forEach {
            assertFalse(RepoIconSources.isRaster(it.toByteArray()))
        }
        assertTrue(RepoIconSources.isRaster(byteArrayOf(0x89.toByte(),0x50,0x4e,0x47,13,10,26,10,0,0,0,0)))
        assertTrue(RepoIconSources.isRaster("RIFF1234WEBP".toByteArray()))
    }
    @Test
    fun apkIconCacheKeyIsPortableAndDoesNotMixRepositories() {
        fun file(source: Source, path: String) = RepoIconSources.archiveFilename(RepoRef(source, path))
        val relay = file(Source.GITHUB, "INetrois/relay-android")
        org.junit.Assert.assertTrue(Regex("[0-9a-f]{64}\\.png").matches(relay))
        org.junit.Assert.assertEquals(relay, file(Source.GITHUB, "inetrois/Relay-Android"))
        org.junit.Assert.assertNotEquals(relay, file(Source.GITHUB, "Other/relay-android"))
        org.junit.Assert.assertNotEquals(relay, file(Source.GITLAB, "INetrois/relay-android"))
    }
}
