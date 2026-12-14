package app.relay.data

import org.junit.Assert.*
import org.junit.Test

class ObtainiumImporterTest {
    private val importer = ObtainiumImporter()

    @Test fun importsAnExportWithoutCredentialsOrInstallClaims() {
        val result = importer.parse("""
          {"schemaVersion":1,"apps":[
            {"url":"https://github.com/ImranR98/Obtainium","name":"Obtainium","githubToken":"secret",
              "additionalSettings":"{\"includePrereleases\":true}","installedVersion":"bogus"},
            {"url":"https://github.com/imranr98/obtainium"},
            {"url":"https://gitlab.com/fdroid/fdroidclient","name":"F-Droid"},
            {"url":"https://example.org/something.apk"}]}
        """.trimIndent())
        assertEquals(2, result.apps.size)
        assertEquals(Source.GITHUB, result.apps[0].ref.source)
        assertTrue(result.apps[0].includePrerelease)
        assertEquals("fdroid/fdroidclient", result.apps[1].ref.path)
        assertEquals(1, result.skipped)
        assertEquals(1, result.duplicates)
    }

    @Test fun skipsUnsupportedCustomFilters() {
        val result = importer.parse("""[{"url":"https://github.com/example/app","additionalSettings":{"trackOnly":true}}]""")
        assertTrue(result.apps.isEmpty())
        assertEquals(1, result.skipped)
    }

    @Test(expected = ImportFormatException::class)
    fun rejectsNonBackup() {
        importer.parse("""{"url":"https://github.com/example/app"}""")
    }
}
