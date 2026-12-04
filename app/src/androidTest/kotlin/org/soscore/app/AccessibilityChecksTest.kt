package org.soscore.app

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.accessibility.enableAccessibilityChecks
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.tryPerformAccessibilityChecks
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityCheckResultUtils
import com.google.android.apps.common.testing.accessibility.framework.AccessibilityViewCheckResult
import com.google.android.apps.common.testing.accessibility.framework.checks.TouchTargetSizeCheck
import com.google.android.apps.common.testing.accessibility.framework.integrations.espresso.AccessibilityValidator
import com.google.android.apps.common.testing.accessibility.framework.uielement.ViewHierarchyElement
import java.io.File
import kotlin.test.assertFails
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.Description
import org.hamcrest.Matcher
import org.hamcrest.TypeSafeMatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.soscore.app.editor.EditorScreen
import org.soscore.app.editor.EditorViewModel
import org.soscore.app.library.RecentFiles
import org.soscore.app.playback.AndroidMidiPlayer
import org.soscore.app.sample.SampleScore
import org.soscore.layout.ScoreLayouter

/**
 * Google's Accessibility Test Framework, the checks Accessibility Scanner makes, run on every screen and dialog, on a
 * device or emulator (`./gradlew :app:connectedDebugAndroidTest`), as they need its accessibility services:
 * touch targets of at least 48dp, a name for everything that can be used, no two things to tap in one place, and
 * text that isn't cut off, and text's color contrast, from a picture of the screen. (`ThemeContrastTest` and
 * `ScoreContrastTest` check the other color pairs.) Each test opens a screen, then checks everything on it.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class AccessibilityChecksTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Starts each test from the Library, with no draft to recover and no recent files: run on a test device only. */
    @Before
    fun start() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "documents").deleteRecursively()
        File(context.filesDir, "thumbnails").deleteRecursively()
        runBlocking { RecentFiles.of(context).all.first().forEach { RecentFiles.of(context).remove(it) } }
        compose.enableAccessibilityChecks(
            AccessibilityValidator().setRunChecksFromRootView(true).setSuppressingResultMatcher(SCORE_SYMBOL_SIZES),
        )
    }

    /** The checks find a problem when there is one. */
    @Test
    fun checksFindAProblem() {
        compose.setContent { Box(Modifier.size(10.dp).clickable {}) }
        assertFails { check() }
    }

    private fun shows(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    private fun check() = compose.onRoot().tryPerformAccessibilityChecks()

    private fun editor(): EditorViewModel {
        val viewModel = EditorViewModel()
        compose.setContent { SoscoreTheme { EditorScreen(viewModel = viewModel) } }
        shows("Edit mode")
        return viewModel
    }

    /** The Library, empty and with a recent score. */
    @Test
    fun library() {
        compose.setContent { SoscoreTheme { SoscoreApp() } }
        shows("No recent scores yet")
        check()
        val file = File(compose.activity.cacheDir, "Song.musicxml").apply { writeText("") }
        runBlocking {
            RecentFiles.of(compose.activity)
                .record(
                    Uri.fromFile(file).toString(),
                    file.name,
                    "A song",
                    ScoreLayouter().layout(SampleScore.create()),
                )
        }
        shows("A song")
        check()
        compose.onNodeWithText("About").performClick()
        shows("About SOScore")
        check()
    }

    /** The New Score form, and its menus. */
    @Test
    fun newScoreForm() {
        compose.setContent { SoscoreTheme { SoscoreApp() } }
        shows("No recent scores yet")
        compose.onAllNodesWithText("New score").onFirst().performClick()
        shows("Add instrument")
        check()
        // Above the on-screen keyboard, the form may need scrolling to it.
        compose.onNodeWithText("Add instrument").performScrollTo().performClick()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Violin, treble clef")).fetchSemanticsNodes().isNotEmpty()
        }
        check()
    }

    /** The editor, in Edit and Add mode, with a selection. */
    @Test
    fun editorModes() {
        editor()
        check()
        compose.onNodeWithText("Add").performClick()
        shows("Add mode")
        check()
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { pressKey(Key.C) }
        shows("Entered")
        compose.onNodeWithText("Edit").performClick()
        score.requestFocus()
        score.performKeyInput { pressKey(Key.DirectionRight) }
        shows("Selected")
        check()
    }

    /** The editor while it plays: Stop in place of Play, and the measure playing outlined. */
    @Test
    fun playing() {
        val viewModel = editor()
        compose.runOnUiThread { viewModel.playback.attach(AndroidMidiPlayer(compose.activity)) }
        compose.onNodeWithText("Play").performClick()
        shows("Playing from measure")
        compose.waitUntil(TIMEOUT) { compose.onAllNodesWithText("Stop").fetchSemanticsNodes().isNotEmpty() }
        check()
        compose.onNodeWithText("Stop").performClick()
        shows("Stopped")
    }

    /** The File menu, a sign panel, the shortcuts and the save question. */
    @Test
    fun menusAndDialogs() {
        editor()
        // The File menu, or on a phone the "More options" menu that holds its items.
        val file = compose.onAllNodesWithText("File").fetchSemanticsNodes().isNotEmpty()
        if (file) {
            compose.onNodeWithText(
                "File",
            ).performClick()
        } else {
            compose.onNodeWithContentDescription("More options").performClick()
        }
        shows("Save as…")
        check()
        compose.onNodeWithText("New score").performClick()
        shows("Add instrument")
        compose.onNodeWithText("Cancel").performClick()
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.Slash) } }
        shows("Keyboard shortcuts")
        check()
    }

    private companion object {
        const val TIMEOUT = 10_000L

        /**
         * The one result let through: a symbol in the score smaller than 48dp. Engraved music is denser than that, so
         * each note, rest and sign is a node the size it's drawn. Taps reach it all the same, as each tap goes to the
         * nearest symbol within 48dp; the keyboard and screen readers reach every symbol in reading order; and each
         * node has its actions. Any other control smaller than 48dp still fails.
         */
        val SCORE_SYMBOL_SIZES: Matcher<AccessibilityViewCheckResult> = allOf(
            AccessibilityCheckResultUtils.matchesCheck(TouchTargetSizeCheck::class.java),
            AccessibilityCheckResultUtils.matchesElements(InScore()),
        )
    }

    /** Matches an element inside the score: one with the score's node, "Sheet music", above it. */
    private class InScore : TypeSafeMatcher<ViewHierarchyElement>() {
        override fun matchesSafely(element: ViewHierarchyElement): Boolean {
            var parent: ViewHierarchyElement? = element.getParentView()
            while (parent != null) {
                val name: String? = parent.getContentDescription()?.toString()
                if (name == "Sheet music") return true
                parent = parent.getParentView()
            }
            return false
        }

        override fun describeTo(description: Description) {
            description.appendText("inside the score")
        }
    }
}
