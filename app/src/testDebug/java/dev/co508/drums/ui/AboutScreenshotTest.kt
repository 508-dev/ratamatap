package dev.co508.drums.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.co508.drums.R
import dev.co508.drums.ui.settings.AboutContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class AboutScreenshotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun aboutSectionsLinksAndLicenses() = checkAbout(1f)

    @Test fun aboutSectionsLinksAndLicensesAtLargeFont() = checkAbout(2f)

    @Test fun linksOpenExternalViewIntents() {
        val application = ApplicationProvider.getApplicationContext<Application>()
        compose.setContent { MaterialTheme { AboutContent("test-version", {}) } }
        for ((label, url) in listOf(
            "Source code" to "https://github.com/508-dev/ratamatap",
            "508.dev" to "https://508.dev",
        )) {
            compose.onNodeWithText(label).performScrollTo().performClick()
            val intent = shadowOf(application).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, intent.action)
            assertEquals(url, intent.dataString)
        }
    }

    private fun checkAbout(fontScale: Float) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val opened = mutableListOf<String>()
        var licensesOpened = false
        val handler =
            object : UriHandler {
                override fun openUri(uri: String) {
                    opened += uri
                }
            }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalUriHandler provides handler,
            ) {
                MaterialTheme { AboutContent("test-version", { licensesOpened = true }) }
            }
        }
        val suffix = if (fontScale > 1f) "-large-font" else ""

        fun capture(section: String = "") {
            compose.onRoot().captureRoboImage("src/testDebug/screenshots/settings-about$section$suffix.png")
        }
        compose.onNodeWithText("Ratamatap").assertIsDisplayed()
        compose.onNodeWithText("Version test-version").assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.about_app_title)).assertIsDisplayed()
        capture()
        compose.onNodeWithText(context.getString(R.string.about_508_body)).performScrollTo().assertIsDisplayed()
        capture("-508")
        compose
            .onNodeWithText(
                context.getString(R.string.about_monetization_body),
            ).performScrollTo()
            .assertIsDisplayed()
        capture("-monetization")
        compose.onNodeWithText(context.getString(R.string.about_license_line)).performScrollTo().assertIsDisplayed()
        capture("-licenses")
        // Interact only after screenshots: native ripple timing is not controlled by the Compose test clock.
        for ((label, url) in listOf(
            "Source code" to "https://github.com/508-dev/ratamatap",
            "508.dev" to "https://508.dev",
        )) {
            compose.onNodeWithText(url).performScrollTo().assertIsDisplayed()
            compose
                .onNodeWithText(label)
                .assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .performClick()
        }
        assertEquals(listOf("https://github.com/508-dev/ratamatap", "https://508.dev"), opened)
        compose
            .onNodeWithText("Licenses and credits")
            .performScrollTo()
            .assertHasClickAction()
            .performClick()
        assertEquals(true, licensesOpened)
    }
}
