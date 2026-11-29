package com.jujidaw.ui.create

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jujidaw.ui.main.MainScreen
import com.jujidaw.ui.theme.JujiDawTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CreateWorkspaceCatalogueTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun createSoundPillOpensCatalogueFiltersDrumsAndUnwindsLifoBack() {
        composeRule.setContent {
            JujiDawTheme {
                MainScreen()
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio-workspace-create").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        val minimumPx = 44f * composeRule.activity.resources.displayMetrics.density
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val pillBounds = composeRule.onNodeWithTag("create-sound-pill").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Sound pill clipped: $pillBounds vs $rootBounds", pillBounds.right <= rootBounds.right)
        assertTrue("Sound pill height < 44dp", pillBounds.height >= minimumPx)

        composeRule.onNodeWithTag("create-sound-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertIsDisplayed()

        // Verify narrow category chip (FX) meets >= 44dp minimum touch bounds cleanly.
        composeRule
            .onNodeWithTag("sound-catalogue-categories")
            .performScrollToNode(hasTestTag("sound-catalogue-cat-FX"))
        val fxChipBounds =
            composeRule.onNodeWithTag("sound-catalogue-cat-FX").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("FX chip width < 44dp: $fxChipBounds", fxChipBounds.width >= minimumPx)
        assertTrue("FX chip height < 44dp: $fxChipBounds", fxChipBounds.height >= minimumPx)

        composeRule
            .onNodeWithTag("sound-catalogue-categories")
            .performScrollToNode(hasTestTag("sound-catalogue-cat-Drums"))
        composeRule.onNodeWithTag("sound-catalogue-cat-Drums").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sound-catalogue-search").performTextInput("808")
        composeRule.waitForIdle()
        composeRule
            .onNode(hasText("808 Kick") and hasAnyAncestor(hasTestTag("sound-catalogue-list")))
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("sound-catalogue-sheet").assertDoesNotExist()
        composeRule
            .onNodeWithTag("create-sound-pill")
            .assertIsDisplayed()
            .assertTextContains("808 Kick", substring = true)

        // Save trigger opens Soot Save Sound Preset dialog cleanly.
        composeRule.onNodeWithTag("create-sound-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-save").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Save Sound Preset").assertIsDisplayed()
        composeRule.onNodeWithText("Cancel").performClick()
        composeRule.waitForIdle()

        // Hardware Back closes Sound Catalogue cleanly without leaving Create workspace.
        composeRule.runOnUiThread {
            composeRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("create-sound-pill").assertIsDisplayed()

        // Scrim tap outside the 92%-width sheet also dismisses Sound Catalogue cleanly.
        composeRule.onNodeWithTag("create-sound-pill").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("sound-catalogue-scrim").performTouchInput {
            click(Offset(x = width * 0.04f, y = height * 0.5f))
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sound-catalogue-sheet").assertDoesNotExist()
        composeRule.onNodeWithTag("create-sound-pill").assertIsDisplayed()
    }

    @Test
    fun landscapeCreateHeaderPlacesSoundPillInlineWithoutClippingPads() {
        composeRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        composeRule.waitUntil(5_000) {
            composeRule.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        }
        composeRule.setContent {
            JujiDawTheme {
                MainScreen()
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("studio-workspace-create").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        val screenWidth = composeRule.activity.resources.displayMetrics.widthPixels.toFloat()
        val subModeBounds = composeRule.onNodeWithTag("create-submode-selector").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val performBounds = composeRule.onNodeWithTag("create-perform-selector").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val pillBounds = composeRule.onNodeWithTag("create-sound-pill").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val padsBounds = composeRule.onNodeWithTag("pads-root").assertIsDisplayed().fetchSemanticsNode().boundsInRoot

        assertTrue("Landscape pill clipped: $pillBounds vs $screenWidth", pillBounds.right <= screenWidth)
        assertTrue("Landscape pads clipped: $padsBounds vs $screenWidth", padsBounds.right <= screenWidth)
        assertTrue(
            "Expected inline single-row header in landscape: sub=$subModeBounds, pill=$pillBounds",
            kotlin.math.abs(pillBounds.top - subModeBounds.top) < 12f && performBounds.right < pillBounds.left + 4f,
        )
    }
}
