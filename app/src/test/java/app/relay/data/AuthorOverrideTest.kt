package app.relay.data

import app.relay.authorPreferenceKey
import org.junit.Assert.*
import org.junit.Test

class AuthorOverrideTest {
    @Test fun normalizesDisplayWhitespaceAndControls() {
        assertEquals("Команда Relay", normalizeAuthorOverride(" \tКоманда \n\u202E Relay\u2069 \u0000 "))
        assertNull(normalizeAuthorOverride(null))
        assertNull(normalizeAuthorOverride("\u0000\u200B \n"))
    }

    @Test fun countsCodePointsAndKeepsIntentionalSpelling() {
        assertEquals("Á 👩‍💻", normalizeAuthorOverride("Á 👩‍💻"))
        val exact = "🫖".repeat(AUTHOR_OVERRIDE_MAX_LENGTH)
        assertEquals(exact, normalizeAuthorOverride("  $exact  "))
        assertThrows(IllegalArgumentException::class.java) { normalizeAuthorOverride(exact + "а") }
    }

    @Test fun associatesOverrideWithProviderAndCanonicalRepo() {
        val github = RepoRef(Source.GITHUB, "Owner/Project")
        assertEquals(authorPreferenceKey(github), authorPreferenceKey(RepoRef(Source.GITHUB, "owner/project")))
        assertNotEquals(authorPreferenceKey(github), authorPreferenceKey(RepoRef(Source.GITLAB, "owner/project")))
        assertNotEquals(
            authorPreferenceKey(RepoRef(Source.GITLAB, "group/alpha/project")),
            authorPreferenceKey(RepoRef(Source.GITLAB, "group/beta/project")),
        )
    }
}
