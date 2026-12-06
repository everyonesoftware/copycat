package org.everyonesoftware.copycat

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.InterruptedIOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import net.everyonesoftware.android.updates.GitHubApkClient
import net.everyonesoftware.android.updates.GitHubApkOffer
import net.everyonesoftware.android.updates.UpdatePanelOffer
import net.everyonesoftware.android.updates.UpdatePanelStage
import net.everyonesoftware.android.updates.UpdatePanelState

/** Activity-scoped; Settings rendering never owns operations or the verified APK. */
internal class CopycatUpdateController(private val app: Application) : AndroidViewModel(app) {
    private val client = GitHubApkClient("everyonesoftware", "copycat", "copycat")
    private val manager = app.packageManager
    private val installed = installedInfo(0)
    private val installedVersion = installed.versionName ?: "Unknown"
    private val installedBuild = installed.buildCode()
    private val downloadDirectory = File(app.cacheDir, "copycat-update-download")
    private val installDirectory = File(app.cacheDir, "copycat-update-install")
    private var offer: GitHubApkOffer? = null
    private var candidate: File? = null
    private var flight: ExternalFlight? = null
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
            var verified: File? = null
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
                    verify(temp, release)
                    ensureDirectory(installDirectory)
                    val target = File(installDirectory, temp.name)
                    check(!target.exists() && temp.renameTo(target))
                    verified = target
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
        installHint = null
        setStage(UpdatePanelStage.READY)
        if (!canRequestInstall()) {
            launchExternal(ExternalFlight.PERMISSION, launchPermission,
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", app.packageName, null)))
            return
        }
        setStage(UpdatePanelStage.VERIFYING)
        viewModelScope.launch {
            val intent = try {
                runInterruptible(Dispatchers.IO) {
                    verify(apk, release)
                    installerIntent(apk)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                candidate = null
                apk.discard()
                setStage(UpdatePanelStage.ERROR, "Couldn't prepare the verified update. Download it again.")
                return@launch
            }
            setStage(UpdatePanelStage.READY)
            launchExternal(ExternalFlight.INSTALLER, launchInstaller, intent)
        }
    }

    fun permissionReturned() {
        if (flight != ExternalFlight.PERMISSION) return
        clearExternalFlight()
        // Permission is not confirmation for this APK. A second explicit Install is required.
        installHint = if (canRequestInstall()) "Permission granted. Tap Install update to continue."
            else "To install, allow Copycat to install unknown apps in Android settings."
    }

    fun installerReturned(completed: Boolean) {
        if (flight != ExternalFlight.INSTALLER) return
        clearExternalFlight()
        installHint = if (completed) "Android finished installing the update." else "The update wasn’t installed. You can try again."
    }

    private fun launchExternal(which: ExternalFlight, launch: (Intent) -> Boolean, intent: Intent) {
        flight = which
        waitingForAndroid = true
        try {
            if (!launch(intent)) clearExternalFlight()
        } catch (_: RuntimeException) {
            clearExternalFlight()
            setStage(UpdatePanelStage.READY, if (which == ExternalFlight.PERMISSION)
                "Couldn't open Android’s install permission settings." else "Couldn't open Android’s package installer.")
        }
    }

    private fun clearExternalFlight() {
        flight = null
        waitingForAndroid = false
    }

    private fun busy() = waitingForAndroid || panel.stage in setOf(
        UpdatePanelStage.CHECKING, UpdatePanelStage.DOWNLOADING, UpdatePanelStage.VERIFYING,
    )

    private fun setStage(stage: UpdatePanelStage, error: String? = null) {
        panel = panel.copy(stage = stage, error = error, release = offer?.let {
            UpdatePanelOffer("${it.build}:${it.sha256}", "Version ${it.version}", it.size, it.changelog)
        })
    }

    private fun canRequestInstall(): Boolean = try {
        manager.canRequestPackageInstalls()
    } catch (_: SecurityException) {
        false
    }

    private fun verify(file: File, release: GitHubApkOffer) = verifyUpdateApk(
        file, release.size, release.sha256, app.packageName, release.build, release.version,
        installedIdentity = { identity(null) }, archiveIdentity = { identity(file) },
    )

    @Suppress("DEPRECATION")
    private fun installerIntent(apk: File): Intent {
        check(apk.canonicalFile.parentFile == installDirectory.canonicalFile)
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.updates", apk)
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("Copycat update", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(Intent.EXTRA_RETURN_RESULT, true)
        }
        // Send the private APK only to a system handler with platform install authority.
        val installer = manager.queryIntentActivities(intent, PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
            .firstOrNull { manager.checkPermission("android.permission.INSTALL_PACKAGES", it.activityInfo.packageName) == PackageManager.PERMISSION_GRANTED }
            ?.activityInfo ?: error("No system package installer")
        return intent.setClassName(installer.packageName, installer.name)
    }

    @Suppress("DEPRECATION")
    private fun identity(file: File?): UpdateApkIdentity {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val info = checkNotNull(if (file == null) installedInfo(flags) else manager.getPackageArchiveInfo(file.path, flags))
        val signers = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.signingInfo?.apkContentsSigners else info.signatures
        val application = checkNotNull(info.applicationInfo)
        return UpdateApkIdentity(info.packageName, info.buildCode(), info.versionName,
            application.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0, signers.orEmpty().map { it.toByteArray() })
    }

    @Suppress("DEPRECATION")
    private fun installedInfo(flags: Int) = manager.getPackageInfo(app.packageName, flags)

    @Suppress("DEPRECATION")
    private fun PackageInfo.buildCode() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    override fun onCleared() {
        cancellation?.set(true)
        // Keep an APK that Android may still be staging. It is private and cache-evictable.
        if (flight != ExternalFlight.INSTALLER) candidate?.discard()
    }

    private enum class ExternalFlight { PERMISSION, INSTALLER }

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