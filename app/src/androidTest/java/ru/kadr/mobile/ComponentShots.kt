package ru.kadr.mobile

import android.graphics.Bitmap
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

/**
 * Screenshots of the design-system specimens (ComponentPreviews.kt) on a device, with real TMDB posters. Runs only with
 * -Pandroid.testInstrumentationRunnerArguments.kadrAudit=<label>, like AuditScreens: research/audit/shoot.sh with
 * KADR_SHOTS=ComponentShots. Writes /sdcard/Download/kadr-audit/<label>/<specimen>.png.
 */
class ComponentShots {
    @get:Rule val ui = createEmptyComposeRule()

    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val label: String? = InstrumentationRegistry.getArguments().getString("kadrAudit")
    private val dir get() = "/sdcard/Download/kadr-audit/$label"
    private var animatorScale = "1"

    @Before fun gate() {
        // Before anything draws: the palette is fixed when Theme.kt is first touched (debug builds only).
        InstrumentationRegistry.getArguments().getString("kadrPalette")?.let { System.setProperty("kadr.palette", it) }
        assumeTrue("component shots run only with -Pandroid.testInstrumentationRunnerArguments.kadrAudit", label != null)
        check(instrumentation.targetContext.packageName.endsWith(".qa"))
        shell("mkdir -p $dir")
        // The loading placeholder pulses forever, and Compose never goes idle under an endless animation; with
        // animations off it holds still, which is also what reduce-motion users see.
        animatorScale = shell("settings get global animator_duration_scale").trim().ifEmpty { "1" }
        shell("settings put global animator_duration_scale 0")
        // Posters and their ambient colours in the cache before the first frame, so every shot shows real artwork.
        val posters = PosterRepository.get(instrumentation.targetContext)
        runBlocking {
            SampleFilms.all.forEach { film -> ImageSize.entries.take(2).forEach { posters.poster(film.id, it) } }
        }
    }

    @After fun restore() {
        if (label != null) shell("settings put global animator_duration_scale $animatorScale")
    }

    @Test fun specimens() {
        var current by mutableStateOf(componentSpecimens.first())
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    Box(Modifier.fillMaxWidth().wrapContentHeight().testTag("specimen")) { current.second() }
                }
            }
            for (specimen in componentSpecimens) {
                ui.runOnIdle { current = specimen }
                ui.waitForIdle()
                save(specimen.first)
            }
        }
    }

    private fun save(name: String) {
        val bitmap = ui.onNodeWithTag("specimen").captureToImage().asAndroidBitmap()
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        // tee echoes everything to stdout: drain it on another thread, or a PNG larger than the pipe buffer deadlocks
        // both ends (the first version of this test hung on the fourth specimen).
        val (out, input) = instrumentation.uiAutomation.executeShellCommandRw("tee $dir/$name.png")
        val drain = thread { ParcelFileDescriptor.AutoCloseInputStream(out).use { it.readBytes() } }
        ParcelFileDescriptor.AutoCloseOutputStream(input).use { it.write(png) }
        drain.join(30_000)
        check(!drain.isAlive) { "tee did not finish writing $name.png" }
    }

    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .bufferedReader().readText()
}
