package org.everyonesoftware.copycat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateInstallFlowTest {
    @get:Rule val cache = TemporaryFolder()

    @Test fun leavingForegroundInvalidatesOnlyTheOldTap() {
        val flow = UpdateInstallFlow()
        val apk = StagedUpdate(cache.newFile())
        val oldTap = checkNotNull(flow.begin())
        assertNull(flow.begin())
        flow.invalidatePreparation()
        val newTap = checkNotNull(flow.begin())
        assertFalse(flow.launch(oldTap, UpdateDestination.INSTALLER, apk) { error("stale launch") })
        assertTrue(flow.launch(newTap, UpdateDestination.INSTALLER, apk) { true })
        assertFalse(flow.launch(newTap, UpdateDestination.INSTALLER, apk) { error("duplicate launch") })
    }

    @Test fun permissionReturnRequiresAFreshTapAndDoesNotHandOffTheFile() {
        val flow = UpdateInstallFlow()
        val apk = StagedUpdate(cache.newFile())
        var launches = 0
        val tap = checkNotNull(flow.begin())
        assertTrue(flow.launch(tap, UpdateDestination.PERMISSION, apk) { launches++; true })
        flow.invalidatePreparation() // Activity pauses while Android Settings is open.
        assertNull(flow.begin())
        assertFalse(flow.returned(UpdateDestination.INSTALLER))
        assertTrue(flow.returned(UpdateDestination.PERMISSION))
        assertFalse(flow.launch(tap, UpdateDestination.INSTALLER, apk) { error("permission is not consent") })
        assertEquals(1, launches)
        assertNotNull(flow.begin())
        apk.discard()
        assertFalse(apk.file.exists())
    }

    @Test fun handedOffFileSurvivesInstallerReturnAndLaterCleanup() {
        val flow = UpdateInstallFlow()
        val apk = StagedUpdate(cache.newFile())
        val tap = checkNotNull(flow.begin())
        assertTrue(flow.launch(tap, UpdateDestination.INSTALLER, apk) { true })
        assertTrue(flow.returned(UpdateDestination.INSTALLER))
        apk.discard()
        assertTrue(apk.file.isFile)
    }

    @Test fun rejectedAndThrowingLaunchesReleaseTheGateWithoutKeepingTheFile() {
        val flow = UpdateInstallFlow()
        val apk = StagedUpdate(cache.newFile())
        assertFalse(flow.launch(checkNotNull(flow.begin()), UpdateDestination.INSTALLER, apk) { false })
        assertThrows(IllegalStateException::class.java) {
            flow.launch(checkNotNull(flow.begin()), UpdateDestination.INSTALLER, apk) { error("launch failed") }
        }
        assertFalse(flow.waitingForAndroid)
        assertNotNull(flow.begin())
        apk.discard()
        assertFalse(apk.file.exists())
    }

    @Test fun coldRestartIgnoresStaleResultsAndCannotReuseAnOldTap() {
        val previous = UpdateInstallFlow()
        val apk = StagedUpdate(cache.newFile())
        val tap = checkNotNull(previous.begin())
        assertTrue(previous.launch(tap, UpdateDestination.INSTALLER, apk) { true })
        val restarted = UpdateInstallFlow()
        assertFalse(restarted.returned(UpdateDestination.INSTALLER))
        assertFalse(restarted.waitingForAndroid)
        assertFalse(restarted.launch(tap, UpdateDestination.INSTALLER, apk) { error("cold restart launch") })
        assertTrue(apk.file.isFile)
    }
}
