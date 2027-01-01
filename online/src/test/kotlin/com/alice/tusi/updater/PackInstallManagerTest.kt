package com.alice.tusi.updater

import org.junit.Assert.assertFalse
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
        assertFalse(PackInstallManager.verifySignerPin("com.alice.tusi", emptyList()))
        assertFalse(PackInstallManager.verifySignerPin(null, listOf(tusiPin)))
        assertFalse(PackInstallManager.verifySignerPin("", listOf(tusiPin)))

        // Future unpinned pack still requires at least one certificate.
        assertTrue(PackInstallManager.verifySignerPin("com.alice.toast.futurepack", listOf(glassPin)))
        assertFalse(PackInstallManager.verifySignerPin("com.alice.toast.futurepack", emptyList()))
    }
}
