package org.everyonesoftware.copycat

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInfo
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.InterruptedIOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import net.everyonesoftware.android.updates.GitHubApkClient
import net.everyonesoftware.android.updates.GitHubApkOffer
import net.everyonesoftware.android.updates.UpdateApkExpectation
import net.everyonesoftware.android.updates.UpdateApkHandoff
import net.everyonesoftware.android.updates.UpdateApkInstaller
import net.everyonesoftware.android.updates.UpdateApkVerifier
import net.everyonesoftware.android.updates.UpdatePanelOffer
import net.everyonesoftware.android.updates.UpdatePanelStage
import net.everyonesoftware.android.updates.UpdatePanelState

/** Activity-scoped; Settings rendering never owns operations or the verified APK. */
internal class CopycatUpdateController(private val app: Application) : AndroidViewModel(app) {
    private val client = GitHubApkClient("everyonesoftware", "copycat", "copycat")
    private val apkInstaller = UpdateApkInstaller(app)
    private val apkVerifier = UpdateApkVerifier(app)
    @Suppress("DEPRECATION")
    private val installed = app.packageManager.getPackageInfo(app.packageName, 0)
    private val installedVersion = installed.versionName ?: "Unknown"
    private val installedBuild = installed.buildCode()
    private val downloadDirectory = File(app.cacheDir, "copycat-update-download")
    private val installDirectory = apkInstaller.stagingDirectory
    private val installFlow = UpdateInstallFlow()
    private var offer: GitHubApkOffer? = null
    // Never reconstruct READY from a cached file or restore an outstanding launch after process death.
    private var candidate: StagedUpdate? = null
    private var cancellation: AtomicBoolean? = null

    private val received = MutableStateFlow(0L)
    val downloadedBytes = received.asStateFlow()
    var panel by mutableStateOf(UpdatePanelState(installedVersion, UpdatePanelStage.IDLE, false, null, null, 0L))
        private set
    var waitingForAndroid by mutableStateOf(false)
        private set
    var installHint by mutableStateOf<String?>(null)
        private set
    var cancelling by mutableStateOf(false)
        private set

    // All entry points are called on main. Only the byte counter and cancellation flag cross threads.
    fun check() {
        if (busy()) return
        setStage(UpdatePanelStage.CHECKING)
        val oldCandidate = candidate
        candidate = null
        offer = null
        received.value = 0
        installHint = null
        viewModelScope.launch {
            try {
                val found = runInterruptible(Dispatchers.IO) {
                    oldCandidate?.discard()
                    client.check(installedBuild)
                }
                require(found == null || found.build > installedBuild)
                offer = found
                panel = panel.copy(hasChecked = true)
                setStage(if (found == null) UpdatePanelStage.IDLE else UpdatePanelStage.AVAILABLE)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                setStage(UpdatePanelStage.ERROR, "Couldn't check for updates. Try again.")
            }
        }
    }

    fun download() {
        val release = offer ?: return
        if (busy() || panel.stage !in setOf(UpdatePanelStage.AVAILABLE, UpdatePanelStage.ERROR)) return
        val stop = AtomicBoolean(false)
        cancellation = stop
        received.value = 0
        setStage(UpdatePanelStage.DOWNLOADING)
        viewModelScope.launch {
            var staged: File? = null
            var verified: StagedUpdate? = null
            try {
                runInterruptible(Dispatchers.IO) {
                    throwIfStopped(stop)
                    ensureDirectory(downloadDirectory)
                    val temp = File.createTempFile("copycat-", ".apk", downloadDirectory)
                    staged = temp
                    client.download(release, temp) { bytes ->
                        throwIfStopped(stop)
                        received.value = bytes.coerceIn(0, release.size)
                    }
                    throwIfStopped(stop)
                }
                if (stop.get()) return@launch
                setStage(UpdatePanelStage.VERIFYING)
                runInterruptible(Dispatchers.IO) {
                    val temp = checkNotNull(staged)
                    apkVerifier.verify(temp, UpdateApkExpectation(release))
                    ensureDirectory(installDirectory)
                    val target = File(installDirectory, temp.name)
                    Files.move(temp.toPath(), target.toPath())
                    verified = StagedUpdate(target)
                }
                candidate = checkNotNull(verified)
                received.value = release.size
                setStage(UpdatePanelStage.READY)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (!stop.get()) setStage(UpdatePanelStage.ERROR, "Couldn't download or verify the update. Nothing was installed. Try again.")
            } finally {
                staged?.discard()
                if (candidate != verified) verified?.discard()
                cancellation = null
                if (cancelling) {
                    received.value = 0
                    cancelling = false
                    setStage(UpdatePanelStage.AVAILABLE)
                }
            }
        }
    }

    fun cancelDownload() {
        if (panel.stage != UpdatePanelStage.DOWNLOADING) return
        cancellation?.set(true)
        // A blocking read can take until the client's read timeout. Don't release the operation
        // gate or accept a late completion while the old request is still unwinding.
        cancelling = true
    }

    fun install(launchPermission: (Intent) -> Boolean, launchInstaller: (Intent) -> Boolean) {
        val apk = candidate ?: return
        val release = offer ?: return
        if (busy() || panel.stage != UpdatePanelStage.READY) return
        val tap = installFlow.begin() ?: return
        installHint = null
        setStage(UpdatePanelStage.VERIFYING)
        viewModelScope.launch {
            val handoff = try {
                runInterruptible(Dispatchers.IO) {
                    apkInstaller.prepare(apk.file, UpdateApkExpectation(release))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                installFlow.invalidatePreparation()
                candidate = null
                apk.discard()
                setStage(UpdatePanelStage.ERROR, "Couldn't prepare the verified update. Download it again.")
                return@launch
            }
            setStage(UpdatePanelStage.READY)
            when (handoff) {
                is UpdateApkHandoff.NeedsPermission -> launchExternal(tap, UpdateDestination.PERMISSION, apk) {
                    launchPermission(handoff.intent)
                }
                is UpdateApkHandoff.Ready -> launchExternal(tap, UpdateDestination.INSTALLER, apk) {
                    launchInstaller(handoff.intent)
                }
            }
        }
    }

    fun invalidateInstallPreparation() = installFlow.invalidatePreparation()

    fun permissionReturned() {
        if (!installFlow.returned(UpdateDestination.PERMISSION)) return
        waitingForAndroid = false
        // Permission is not confirmation for this APK. A second explicit Install is required.
        installHint = if (apkInstaller.canRequestInstall()) "Permission granted. Tap Install update to continue."
            else "To install, allow Copycat to install unknown apps in Android settings."
    }

    fun installerReturned(completed: Boolean) {
        if (!installFlow.returned(UpdateDestination.INSTALLER)) return
        waitingForAndroid = false
        installHint = if (completed) "Android finished installing the update." else "The update wasn’t installed. You can try again."
    }

    private fun launchExternal(tap: UpdateInstallFlow.Tap, destination: UpdateDestination, apk: StagedUpdate, launch: () -> Boolean) {
        try {
            installFlow.launch(tap, destination, apk, launch)
        } catch (_: RuntimeException) {
            setStage(UpdatePanelStage.READY, if (destination == UpdateDestination.PERMISSION)
                "Couldn't open Android’s install permission settings." else "Couldn't open Android’s package installer.")
        } finally {
            waitingForAndroid = installFlow.waitingForAndroid
        }
    }

    private fun busy() = waitingForAndroid || panel.stage in setOf(
        UpdatePanelStage.CHECKING, UpdatePanelStage.DOWNLOADING, UpdatePanelStage.VERIFYING,
    )

    private fun setStage(stage: UpdatePanelStage, error: String? = null) {
        panel = panel.copy(stage = stage, error = error, release = offer?.let {
            UpdatePanelOffer("${it.build}:${it.sha256}", "Version ${it.version}", it.size, it.changelog)
        })
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.buildCode() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    override fun onCleared() {
        cancellation?.set(true)
        installFlow.invalidatePreparation()
        candidate?.discard()
    }

    private companion object {
        fun File.discard() {
            try { delete() } catch (_: SecurityException) { /* Cache eviction can remove unreferenced files. */ }
        }

        fun ensureDirectory(directory: File) {
            check(directory.isDirectory || directory.mkdirs())
            check(directory.canonicalFile == File(directory.parentFile!!.canonicalFile, directory.name))
        }

        fun throwIfStopped(stop: AtomicBoolean) {
            if (stop.get() || Thread.currentThread().isInterrupted) throw InterruptedIOException()
        }
    }
}