package com.macjuu.nanoclawtalk.ui.concepts

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Phase 0 direction concepts: the same Conversation screen in three looks, light and dark.
 * Record with `-Proborazzi.test.record=true`; PNGs land in build/outputs/roborazzi/concepts.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], qualifiers = "w392dp-h850dp-xhdpi")
class ConceptScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    private fun shot(
        style: ConceptStyle,
        file: String,
    ) {
        compose.setContent {
            MaterialTheme { ConceptConversation(style) }
        }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/concepts/$file")
    }

    @Test
    fun aQuietLight() = shot(ConceptStyles.quietLight, "a-quiet-light.png")

    @Test
    fun aQuietDark() = shot(ConceptStyles.quietDark, "a-quiet-dark.png")

    @Test
    fun bTechnicalLight() = shot(ConceptStyles.technicalLight, "b-technical-light.png")

    @Test
    fun bTechnicalDark() = shot(ConceptStyles.technicalDark, "b-technical-dark.png")

    @Test
    fun cExpressiveLight() = shot(ConceptStyles.expressiveLight, "c-expressive-light.png")

    @Test
    fun cExpressiveDark() = shot(ConceptStyles.expressiveDark, "c-expressive-dark.png")
}
