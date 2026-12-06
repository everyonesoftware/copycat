package org.everyonesoftware.copycat

import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdateApkPolicyTest {
    @get:Rule val cache = TemporaryFolder()

    private val packageName = "org.everyonesoftware.copycat"
    private val installed = UpdateApkIdentity(packageName, 3, "0.1.3", false, listOf(byteArrayOf(7)))
    private val newer = installed.copy(build = 4, version = "0.1.4")
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"

    private fun verify(
        payload: String = "abc",
        size: Long = 3,
        sha256: String = digest,
        current: UpdateApkIdentity = installed,
        candidate: UpdateApkIdentity = newer,
    ) = verifyUpdateApk(cache.newFile().apply { writeText(payload) }, size, sha256, packageName, 4, "0.1.4",
        installedIdentity = { current }, archiveIdentity = { candidate })

    @Test fun acceptsExactBytesForNewerUpdateWithSameSigner() = verify()

    @Test fun rejectsPayloadWithWrongSize() {
        assertThrows(IllegalArgumentException::class.java) { verify(size = 2) }
    }

    @Test fun rejectsPayloadWithWrongDigestAtSameSize() {
        assertThrows(IllegalArgumentException::class.java) { verify(payload = "abd") }
    }

    @Test fun rejectsArchiveForDifferentPackage() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(packageName = "$packageName.debug")) }
    }

    @Test fun rejectsArchiveWithDifferentBuildFromOffer() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(build = 5)) }
    }

    @Test fun rejectsArchiveWithDifferentVersionFromOffer() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(version = "v0.1.4")) }
    }

    @Test fun rejectsBuildNoLongerNewerThanInstalled() {
        assertThrows(IllegalArgumentException::class.java) { verify(current = newer) }
    }

    @Test fun rejectsDifferentSigner() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(signers = listOf(byteArrayOf(9)))) }
    }

    @Test fun rejectsAnAdditionalSignerEvenIfOneMatches() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(signers = listOf(byteArrayOf(7), byteArrayOf(9)))) }
    }

    @Test fun rejectsArchiveWithoutSigner() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(signers = emptyList())) }
    }

    @Test fun rejectsDebuggableArchiveForReleaseInstall() {
        assertThrows(IllegalArgumentException::class.java) { verify(candidate = newer.copy(debuggable = true)) }
    }
}