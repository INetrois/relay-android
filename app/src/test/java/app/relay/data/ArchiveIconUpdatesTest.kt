package app.relay.data

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ArchiveIconUpdatesTest {
    @Test fun iconsOnlyRefreshForTheirOwnRepo() = runBlocking {
        val changes = ArchiveIconUpdates()
        val updates = mutableListOf<Long>()
        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            changes.observe("a").collect { updates += it }
        }
        changes.changed("b")
        yield()
        assertEquals(listOf(0L), updates)
        changes.changed("a")
        yield()
        assertEquals(2, updates.size)
        assertTrue(updates.last() > 0L)
        collector.cancelAndJoin()
    }

    @Test fun cachedRevisionsAreBoundedAndRefreshMakesAKeyRecent() = runBlocking {
        val changes = ArchiveIconUpdates(maxKeys = 2)
        changes.changed("a")
        changes.changed("b")
        changes.changed("a")
        changes.changed("c")
        assertEquals(0L, changes.observe("b").first())
        assertTrue(changes.observe("a").first() > 0L)
        assertTrue(changes.observe("c").first() > 0L)
    }
}
