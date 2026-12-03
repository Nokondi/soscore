package org.soscore.benchmark

import android.app.UiAutomation
import android.content.Intent
import android.view.accessibility.AccessibilityManager
import androidx.benchmark.macro.CompilationMode
import androidx.benchmark.macro.ExperimentalMacrobenchmarkApi
import androidx.benchmark.macro.ExperimentalMetricApi
import androidx.benchmark.macro.FrameTimingMetric
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.MacrobenchmarkRule
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.soscore.model.LongScore
import org.soscore.musicxml.MusicXmlWriter

/**
 * How smoothly soscore scrolls the 50-page test score (`LongScore`, 590 measures). Each run opens the score as a file
 * from another app would be opened, with no file picker, then drags down through it while frame times are recorded.
 *
 *     ./gradlew :benchmark:connectedBenchmarkAndroidTest
 *
 * With TalkBack on, every symbol on screen is an accessibility node that moves as the score scrolls. To measure that
 * too, pass `-Pandroid.testInstrumentationRunnerArguments.talkback=true`: TalkBack is turned on for the run and the
 * accessibility services set before are put back after. Only do this on a test device or emulator with TalkBack
 * installed.
 */
@RunWith(AndroidJUnit4::class)
class ScrollBenchmark {
    @get:Rule
    val rule = MacrobenchmarkRule()

    @Test
    fun scrollLongScore() = scroll()

    @Test
    fun scrollLongScoreWithTalkBack() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Pass talkback=true to measure with TalkBack on", arguments.getString("talkback") == "true")
        // The test's own UI automation suspends other accessibility services, unless it's told not to.
        Configurator.getInstance().uiAutomationFlags = UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES
        // TalkBack runs when it's an enabled service and accessibility is switched on; both are put back after.
        val before = listOf(SERVICES, ENABLED).associateWith { shell("settings get secure $it").trim() }
        shell("settings put secure $SERVICES $TALKBACK")
        shell("settings put secure $ENABLED 1")
        try {
            // Measured only once TalkBack is running, which takes a moment to start.
            val context = InstrumentationRegistry.getInstrumentation().context
            val manager = context.getSystemService(AccessibilityManager::class.java)
            val started = (0 until TALKBACK_WAITS).any {
                manager.isTouchExplorationEnabled.also { on -> if (!on) Thread.sleep(TALKBACK_WAIT_MS) }
            }
            check(started) { "TalkBack didn't start" }
            scroll()
        } finally {
            Configurator.getInstance().uiAutomationFlags = 0
            // The command isn't run by a shell, so an empty value can't be quoted: it's deleted instead.
            for ((name, value) in before) {
                val restore = value.takeUnless { it.isEmpty() || it == "null" }
                shell(if (restore == null) "settings delete secure $name" else "settings put secure $name $restore")
            }
        }
    }

    @OptIn(ExperimentalMetricApi::class, ExperimentalMacrobenchmarkApi::class)
    private fun scroll() = rule.measureRepeated(
        packageName = PACKAGE,
        metrics = listOf(FrameTimingMetric()),
        // Leaves the app as installed: resetting its compiled code reinstalls it on Android 13 and older, which
        // deletes its data on the device, such as the recent files and drafts.
        compilationMode = CompilationMode.Ignore(),
        iterations = ITERATIONS,
        // No startup mode: it would close the app again after the score is opened. Each run starts it afresh instead.
        setupBlock = {
            killProcess()
            openLongScore()
        },
    ) {
        val score = device.findObject(By.desc("Sheet music"))
        // Drags start away from the edges, where the system takes them as Back or the taskbar.
        score.setGestureMargin(device.displayWidth / MARGIN_PARTS)
        repeat(DRAGS) { score.scroll(Direction.DOWN, 1f, DRAG_SPEED) }
        device.waitForIdle()
    }

    /** Opens the 50-page score in soscore, as a file shared from this app, and waits until it's shown. */
    private fun MacrobenchmarkScope.openLongScore() {
        val context = InstrumentationRegistry.getInstrumentation().context
        val file = File(context.filesDir, "scores/$NAME")
        if (!file.exists()) {
            file.parentFile?.mkdirs()
            file.outputStream().use { MusicXmlWriter().write(LongScore.create(MEASURES), it) }
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.recordare.musicxml+xml")
            .setPackage(PACKAGE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Android 13 and older don't let a test app in the background start an activity, which the shell may.
        val automation = InstrumentationRegistry.getInstrumentation().getUiAutomation(
            Configurator.getInstance().uiAutomationFlags,
        )
        automation.adoptShellPermissionIdentity(START_FROM_BACKGROUND)
        try {
            context.startActivity(intent)
        } finally {
            automation.dropShellPermissionIdentity()
        }
        check(device.wait(Until.hasObject(By.textStartsWith("Opened Long Sonata")), OPEN_TIMEOUT_MS) == true) {
            val shown = device.findObjects(By.pkg(PACKAGE).text(Pattern.compile(".+"))).map { it.text }
            "soscore didn't open the score. It shows: $shown"
        }
    }

    private fun shell(command: String): String = InstrumentationRegistry.getInstrumentation()
        .getUiAutomation(Configurator.getInstance().uiAutomationFlags)
        .executeShellCommand(command).use { fd ->
            android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().readText()
        }

    private companion object {
        const val PACKAGE = "org.soscore.app"
        const val NAME = "99-soscore-50-pages.musicxml"
        const val MEASURES = 590
        const val ITERATIONS = 5
        const val DRAGS = 10
        const val DRAG_SPEED = 3000
        const val MARGIN_PARTS = 5
        const val OPEN_TIMEOUT_MS = 120_000L
        const val START_FROM_BACKGROUND = "android.permission.START_ACTIVITIES_FROM_BACKGROUND"
        const val TALKBACK_WAITS = 40
        const val TALKBACK_WAIT_MS = 250L
        const val ENABLED = "accessibility_enabled"
        const val SERVICES = "enabled_accessibility_services"
        const val TALKBACK = "com.google.android.marvin.talkback/com.google.android.marvin.talkback.TalkBackService"
    }
}
