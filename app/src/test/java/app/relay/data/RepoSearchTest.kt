package app.relay.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepoSearchTest {
    private val client = ReleaseClient()
    private val relay = RepoRef(Source.GITHUB, "INetrois/relay-android")

    @Test fun relayNameAndRepositoryShorthandResolveWithoutSearchIndex() {
        for (query in listOf("Relay", "relay-android", "Relay Android", "INetrois/relay-android", "https://github.com/INetrois/relay-android")) {
            assertEquals(query, relay, client.exactSearchRef(query))
        }
        assertEquals(RepoRef(Source.GITHUB, "localsend/localsend"), client.exactSearchRef("localsend/localsend"))
    }

    @Test fun arbitraryTextStillUsesSearchAndGitLabUrlStaysGitLab() {
        assertNull(client.exactSearchRef("relay files"))
        assertNull(client.exactSearchRef("https://example.com/fdroid/fdroidclient"))
        assertEquals(RepoRef(Source.GITLAB, "fdroid/fdroidclient"),
            client.exactSearchRef("https://gitlab.com/fdroid/fdroidclient"))
    }
}
