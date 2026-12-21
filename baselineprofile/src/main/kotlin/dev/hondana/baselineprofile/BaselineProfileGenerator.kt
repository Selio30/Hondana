package dev.hondana.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Genera el Baseline Profile de Hondana: arranque y recorrido por las pestañas principales.
 *
 * `./gradlew :app:generateReleaseBaselineProfile` con un móvil o emulador conectado deja el
 * resultado en app/src/release/generated/baselineProfiles/, que se sube al repositorio.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @Test
    fun generate() = rule.collect(packageName = PACKAGE, includeInStartupProfile = true) {
        pressHome()
        startActivityAndWait()
        browseTabs()
    }
}

internal const val PACKAGE = "dev.hondana.app"

/** Biblioteca (con scroll si hay series) → Novedades → Historial → Más → Biblioteca. */
internal fun MacrobenchmarkScope.browseTabs() {
    device.wait(Until.hasObject(By.text("Biblioteca")), 5_000)
    device.findObject(By.scrollable(true))?.let { list ->
        list.setGestureMargin(device.displayWidth / 5)
        list.fling(Direction.DOWN)
        device.waitForIdle()
        list.fling(Direction.UP)
    }
    for (tab in listOf("Novedades", "Historial", "Más", "Biblioteca")) {
        device.findObject(By.text(tab))?.click() ?: continue
        device.waitForIdle()
    }
}
