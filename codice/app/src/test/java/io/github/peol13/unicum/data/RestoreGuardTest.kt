package io.github.peol13.unicum.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestoreGuardTest {
    private val installed = 1_700_000_000_000L

    @Test
    fun restoredDataOnAFreshInstallIsARestore() {
        // Telefono nuovo: Android rimette il profilo prima del primo avvio, l'app è appena installata
        assertTrue(RestoreGuard.isRestore(markerPresent = false, onboarded = true, firstInstallMillis = installed, lastUpdateMillis = installed))
    }

    @Test
    fun updateFromAnOlderVersionIsNotARestore() {
        // Chi aggiorna alla versione con il marcatore: il marcatore manca ma l'app era già installata da prima
        assertFalse(RestoreGuard.isRestore(false, true, installed, installed + 86_400_000L))
    }

    @Test
    fun brandNewUserAndKnownDeviceAreNotARestore() {
        assertFalse(RestoreGuard.isRestore(false, onboarded = false, firstInstallMillis = installed, lastUpdateMillis = installed))
        assertFalse(RestoreGuard.isRestore(markerPresent = true, onboarded = true, firstInstallMillis = installed, lastUpdateMillis = installed))
    }

    @Test
    fun deviceKeysAreTheOnesUserSettingsReads() {
        // Se cambia la versione di uno di questi flag in UserSettings (es. health_history_v4), va cambiata anche qui
        val settings = java.io.File("src/main/java/io/github/peol13/unicum/data/UserSettings.kt").readText()
        RestoreGuard.DEVICE_KEYS.forEach { assertTrue("$it non è più in UserSettings", settings.contains("\"$it\"")) }
    }
}
