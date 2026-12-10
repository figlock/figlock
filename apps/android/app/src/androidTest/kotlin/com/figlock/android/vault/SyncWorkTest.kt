package com.figlock.android.vault

import androidx.test.core.app.ApplicationProvider
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import com.figlock.android.FigLockApp
import com.figlock.android.FolderDrive
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.StoreFailure
import java.io.File

/** Syncing while the app is closed: what the worker does, and what is scheduled when Drive sync is on. */
class SyncWorkTest {
    @get:Rule val temp = TemporaryFolder()

    private val app = ApplicationProvider.getApplicationContext<FigLockApp>()

    private fun drive() = FolderDrive(File(temp.root, "drive"), File(temp.root, "state.properties"))

    @Before
    fun clean() {
        app.vault.remove()
        app.sync.enabled = false
    }

    @After
    fun tidy() {
        app.overrideDrive(null)
        app.vault.remove()
        app.sync.enabled = false
    }

    private fun work(): ListenableWorker.Result =
        runBlocking { TestListenableWorkerBuilder<SyncWorker>(app).build().doWork() }

    private fun states(name: String) =
        WorkManager
            .getInstance(app)
            .getWorkInfosForUniqueWork(name)
            .get()
            .map { it.state }

    @Test
    fun theWorkerPushesALocalVaultToDrive() {
        app.vault.commit(app.vault.startCreation("generated-test-password"))
        app.overrideDrive(drive())
        app.sync.enabled = true
        assertEquals(ListenableWorker.Result.success(), work())
        assertTrue(File(temp.root, "drive/vault.json").exists())
    }

    @Test
    fun theWorkerDoesNothingWhenDriveSyncIsOff() {
        app.vault.commit(app.vault.startCreation("generated-test-password"))
        app.overrideDrive(drive())
        assertEquals(ListenableWorker.Result.success(), work())
        assertFalse(File(temp.root, "drive/vault.json").exists())
    }

    @Test
    fun anUnreachableDriveIsRetriedButASignInProblemIsNot() {
        app.vault.commit(app.vault.startCreation("generated-test-password"))
        val drive = drive()
        app.overrideDrive(drive)
        app.sync.enabled = true
        drive.failWith = StoreFailure.Unavailable()
        assertEquals(ListenableWorker.Result.retry(), work())
        drive.failWith = null
        drive.signedIn = false
        assertEquals(ListenableWorker.Result.success(), work())
    }

    @Test
    fun turningDriveSyncOnSchedulesThePeriodicSyncAndOffCancelsIt() {
        app.sync.enabled = true
        assertTrue(states(SyncScheduler.PERIODIC).any { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.RUNNING })
        app.sync.enabled = false
        assertTrue(states(SyncScheduler.PERIODIC).all { it == WorkInfo.State.CANCELLED })
    }

    @Test
    fun aChangeSchedulesAPushOnlyWhenDriveSyncIsOn() {
        app.sync.noteChange()
        assertTrue("sync is off: nothing scheduled", states(SyncScheduler.PUSH).none { !it.isFinished })
        app.sync.enabled = true
        app.sync.noteChange()
        assertTrue(states(SyncScheduler.PUSH).any { !it.isFinished })
    }
}
