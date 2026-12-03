package org.soscore.app.newscore

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The New Score form keeps what's filled in when Android recreates the screen, as when the device is turned. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class NewScoreRestoreTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `the form is filled in as it was after the screen is recreated`() {
        val restoration = StateRestorationTester(compose)
        restoration.setContent { NewScoreDialog(onCreate = {}, onCancel = {}) }
        compose.onNode(hasSetTextAction() and hasText("Title", substring = true)).performTextReplacement("Duet")
        compose.onNodeWithText("Add instrument").performClick()
        compose.onNodeWithContentDescription("Violin, treble clef").performClick()
        compose.onNodeWithText("Instruments, from the top: Piano and Violin.", substring = true).assertExists()

        restoration.emulateSavedInstanceStateRestore()

        compose.onNode(hasSetTextAction() and hasText("Duet", substring = true)).assertExists()
        compose.onNodeWithText("Instruments, from the top: Piano and Violin.", substring = true).assertExists()
    }
}
