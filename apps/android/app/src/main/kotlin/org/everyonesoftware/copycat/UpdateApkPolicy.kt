package org.everyonesoftware.copycat

import java.io.File
import java.security.MessageDigest

internal data class UpdateApkIdentity(
    val packageName: String,
    val build: Long,
    val version: String?,
    val debuggable: Boolean,
    val signers: List<ByteArray>,
)

internal fun verifyUpdateApk(
    file: File, size: Long, sha256: String, packageName: String, build: Long, version: String,
    installedIdentity: () -> UpdateApkIdentity, archiveIdentity: () -> UpdateApkIdentity,
) {
    require(size > 0 && sha256.length == 64 && sha256.all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' })
    require(file.isFile && file.length() == size)
    val digest = MessageDigest.getInstance("SHA-256")
    var bytes = 0L
    file.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            bytes += count
            require(bytes <= size)
            digest.update(buffer, 0, count)
        }
    }
    require(bytes == size)
    require(digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }.equals(sha256, ignoreCase = true))

    // Compare current APK certificate bytes, never the signing history. Android still verifies the
    // signature cryptographically when it accepts the update through its installer.
    val installed = installedIdentity()
    val archive = archiveIdentity()
    require(installed.packageName == packageName && archive.packageName == packageName)
    require(archive.build == build && archive.build > installed.build && archive.version == version)
    require(!archive.debuggable || installed.debuggable)
    val signer = requireNotNull(installed.signers.singleOrNull())
    require(signer.isNotEmpty() && signer.contentEquals(archive.signers.singleOrNull()))
}