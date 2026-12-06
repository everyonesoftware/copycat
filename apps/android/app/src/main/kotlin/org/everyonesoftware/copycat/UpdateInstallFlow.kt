package org.everyonesoftware.copycat

import java.io.File

internal enum class UpdateDestination { PERMISSION, INSTALLER }

internal class StagedUpdate(val file: File) {
    private var handedOff = false

    fun handedOff() { handedOff = true }

    fun discard() {
        // Android may still read the APK after the activity result. Leave it to cache eviction.
        if (!handedOff) {
            try { file.delete() } catch (_: SecurityException) { /* Cache eviction will clean up. */ }
        }
    }
}

/** Main-thread state only. Neither a pending tap nor an external result is restored after death. */
internal class UpdateInstallFlow {
    class Tap

    private var pending: Tap? = null
    private var flight: UpdateDestination? = null
    val waitingForAndroid get() = flight != null

    fun begin(): Tap? {
        if (pending != null || waitingForAndroid) return null
        return Tap().also { pending = it }
    }

    fun invalidatePreparation() { pending = null }

    fun launch(tap: Tap, destination: UpdateDestination, apk: StagedUpdate, start: () -> Boolean): Boolean {
        if (pending !== tap) return false
        pending = null
        flight = destination
        var started = false
        try {
            started = start()
            if (started && destination == UpdateDestination.INSTALLER) apk.handedOff()
            return started
        } finally {
            if (!started) flight = null
        }
    }

    fun returned(destination: UpdateDestination): Boolean {
        if (flight != destination) return false
        flight = null
        return true
    }
}
