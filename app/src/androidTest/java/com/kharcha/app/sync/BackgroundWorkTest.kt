package com.kharcha.app.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.kharcha.app.KharchaApp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** What is queued for later while the app is closed, and what isn't. The folder is made up; nothing real is synced. */
@RunWith(AndroidJUnit4::class)
class BackgroundWorkTest {
    private val app = ApplicationProvider.getApplicationContext<KharchaApp>()
    private val wm = WorkManager.getInstance(app)
    private fun open(name: String) = wm.getWorkInfosForUniqueWork(name).get().filter { !it.state.isFinished }

    @Before fun setUp() {
        clear()
        app.syncState.update { SyncUiState(enabled = true, folderUri = "content://none/tree/none", folderName = "Test") }
    }
    @After fun clear() {
        app.closed()
        app.syncState.update { SyncUiState() }
        SyncManager.cancelAll(app)
        repeat(50) { if (listOf("sync-soon", "sync-later", "sync-now").any { open(it).isNotEmpty() }) Thread.sleep(100) }
    }

    @Test fun paymentsWhileClosedShareOneLateSync() {
        repeat(5) { SyncManager.requestSoon(app) }
        val queued = open("sync-later").single()
        assertEquals(WorkInfo.State.ENQUEUED, queued.state)
        assertEquals(SyncManager.LATER_MINUTES * 60_000, queued.initialDelayMillis)
        assertTrue(open("sync-soon").isEmpty())
    }
    @Test fun editsInTheOpenAppDontWait() {
        app.opened()
        SyncManager.requestSoon(app)
        assertEquals(30_000L, open("sync-soon").single().initialDelayMillis)
        assertTrue(open("sync-later").isEmpty())
    }
    @Test fun syncingNowReplacesTheLateOne() {
        SyncManager.requestSoon(app)
        SyncManager.syncNowInBackground(app)
        repeat(50) { if (open("sync-later").isNotEmpty()) Thread.sleep(100) }
        assertTrue(open("sync-later").isEmpty())
        // A payment after that is queued again, not forgotten.
        SyncManager.requestSoon(app)
        assertEquals(1, open("sync-later").size)
    }
    @Test fun nothingIsQueuedWithoutSync() {
        app.syncState.update { SyncUiState() }
        SyncManager.requestSoon(app)
        assertTrue(open("sync-later").isEmpty() && open("sync-soon").isEmpty())
    }
}
