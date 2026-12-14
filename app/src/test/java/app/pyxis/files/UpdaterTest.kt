package app.pyxis.files

import app.pyxis.files.update.Updater
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    @Test
    fun comparesVersionsNumerically() {
        assertTrue(Updater.compare("1.10.0", "1.9.2") > 0)
        assertTrue(Updater.compare("1.7.0", "1.6.0") > 0)
        assertTrue(Updater.compare("1.6.0", "1.6.0") == 0)
        assertTrue(Updater.compare("1.6", "1.6.0") == 0)
        assertTrue(Updater.compare("1.5.9", "1.6.0") < 0)
        assertTrue(Updater.compare("2.0.0-beta", "1.99.0") > 0)
    }
}
