package com.alice.tusi.updater

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackInstallManagerTest {
    @Test
    fun verifySignerPinEnforcesOfficialCertsAndFailsClosed() {
        val tusiPin = PackInstallManager.PINNED_SIGNER_SHA256.getValue("com.alice.tusi")
        val glassPin = PackInstallManager.PINNED_SIGNER_SHA256.getValue("com.alice.toast.glass")

        assertTrue(PackInstallManager.verifySignerPin("com.alice.tusi", listOf(tusiPin)))
        assertTrue(PackInstallManager.verifySignerPin("com.alice.tusi", listOf(tusiPin.uppercase())))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.tusi", listOf(glassPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.tusi", listOf(tusiPin, glassPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.tusi", listOf(tusiPin, tusiPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.tusi", emptyList()))
        assertFalse(PackInstallManager.verifySignerPin(null, listOf(tusiPin)))
        assertFalse(PackInstallManager.verifySignerPin("", listOf(tusiPin)))

        // Unpinned packages (including unpublished new packs) must fail closed.
        assertFalse(PackInstallManager.verifySignerPin("com.alice.toast.futurepack", listOf(glassPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.toast.clear", listOf(glassPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.evil.spoof", listOf(tusiPin)))
    }

    @Test
    fun verifyArchiveMetadataChecksPackageVersionAndPin() {
        val glassPin = PackInstallManager.PINNED_SIGNER_SHA256.getValue("com.alice.toast.glass")
        assertNull(
            PackInstallManager.verifyArchiveMetadata(
                archivePackageName = "com.alice.toast.glass",
                archiveVersionCode = 12L,
                expectedPackageName = "com.alice.toast.glass",
                expectedVersionCode = 12L,
                certSha256s = listOf(glassPin),
            ),
        )
        assertNotNull(
            PackInstallManager.verifyArchiveMetadata(
                archivePackageName = "com.alice.toast.glass",
                archiveVersionCode = 11L,
                expectedPackageName = "com.alice.toast.glass",
                expectedVersionCode = 12L,
                certSha256s = listOf(glassPin),
            ),
        )
        assertNotNull(
            PackInstallManager.verifyArchiveMetadata(
                archivePackageName = "com.alice.toast.glass",
                archiveVersionCode = 12L,
                expectedPackageName = "",
                expectedVersionCode = 12L,
                certSha256s = listOf(glassPin),
            ),
        )
        assertNotNull(
            PackInstallManager.verifyArchiveMetadata(
                archivePackageName = "com.alice.toast.glass",
                archiveVersionCode = 12L,
                expectedPackageName = "com.alice.toast.glass",
                expectedVersionCode = 0L,
                certSha256s = listOf(glassPin),
            ),
        )
        assertNotNull(
            PackInstallManager.verifyArchiveMetadata(
                archivePackageName = "com.alice.toast.sugar",
                archiveVersionCode = 12L,
                expectedPackageName = "com.alice.toast.glass",
                expectedVersionCode = 12L,
                certSha256s = listOf(glassPin),
            ),
        )
    }
}
