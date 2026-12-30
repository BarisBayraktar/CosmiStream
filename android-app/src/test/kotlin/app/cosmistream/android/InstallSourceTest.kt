package app.cosmistream.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallSourceTest {
    @Test
    fun storesAreToldFromManualInstalls() {
        for (store in listOf("org.fdroid.fdroid", "com.looker.droidify", "com.machiavelli.fdroid",
                "dev.imranr.obtainium", "app.accrescent.client", "com.aurora.store", "com.android.vending")) {
            assertTrue(store, InstallSource.isStore(store))
        }
        for (other in listOf(null, "com.google.android.packageinstaller", "com.android.packageinstaller", "com.android.shell")) {
            assertFalse(other.toString(), InstallSource.isStore(other))
        }
    }
}
