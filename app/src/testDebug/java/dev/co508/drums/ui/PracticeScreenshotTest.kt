package dev.co508.drums.ui

import android.content.res.Configuration
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import dev.co508.drums.lesson.DirectoryPackSource
import dev.co508.drums.lesson.PackLoader
import dev.co508.drums.lesson.PackResult
import dev.co508.drums.musicxml.MusicXmlImporter
import dev.co508.drums.settings.LessonPreferences
import dev.co508.drums.ui.practice.PLAYBACK_NOTICES
import dev.co508.drums.ui.practice.PracticeContent
import dev.co508.drums.ui.practice.PracticeView
import dev.co508.drums.ui.practice.SCORING_NOTICES
import dev.co508.drums.ui.practice.SPEAKER_NOTE
import dev.co508.drums.ui.practice.UNCALIBRATED_NOTE
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.kxml2.io.KXmlParser
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi")
class PracticeScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val lesson =
        (
            PackLoader(MusicXmlImporter { KXmlParser() }).load(
                DirectoryPackSource(File("src/main/assets/${PackLoader.BUILT_IN_FOLDER}")),
                strict = true,
            ) as PackResult.Success
        ).pack.lessons.single { it.id == "flam" }

    private var latest = LessonPreferences()

    private fun screen(
        view: PracticeView = PracticeView.FALLING_NOTES,
        trainer: Boolean = false,
        progress: String? = null,
        onBack: () -> Unit = {},
    ) {
        compose.setContent {
            var settings by remember { mutableStateOf(LessonPreferences(trainer = trainer)) }
            var selected by remember { mutableStateOf(view) }
            MaterialTheme {
                PracticeContent(
                    lesson,
                    settings,
                    selected,
                    progress != null,
                    settings.tempo,
                    { 0.0 },
                    onChange = {
                        settings = it
                        latest = it
                    },
                    onTempo = {
                        settings = settings.copy(tempo = it)
                        latest = settings
                    },
                    onView = { selected = it },
                    onPlayStop = {},
                    onBack = onBack,
                    progress = progress,
                    tempoStepped = progress != null,
                )
            }
        }
    }

    @Test fun scoringToggleAndItsNote() {
        var scoring = false
        compose.setContent {
            MaterialTheme {
                PracticeContent(
                    lesson,
                    LessonPreferences(),
                    PracticeView.FALLING_NOTES,
                    false,
                    80,
                    { 0.0 },
                    onChange = {},
                    onTempo = {},
                    onView = {},
                    onPlayStop = {},
                    onBack = {},
                    scoring = true,
                    onScoring = { scoring = it },
                    scoringNote = UNCALIBRATED_NOTE,
                    runSummary =
                        listOf(
                            "86% in window (62% green) · 3 missed · 2 extras",
                            "Average +6.2 ms (dragging) · spread ±11.4 ms",
                            "Left +12.0 ms, 2 missed · Right +1.1 ms",
                        ),
                )
            }
        }
        compose.onNodeWithText(UNCALIBRATED_NOTE).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Last scored run").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Score my playing").performScrollTo().performClick()
        assertEquals(false, scoring)
        compose.onNodeWithText("Left +12.0 ms, 2 missed · Right +1.1 ms").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-scoring.png")
    }

    @Test fun accessibleBackButtonNavigatesBack() {
        var returned = false
        screen(onBack = { returned = true })
        compose.onNodeWithContentDescription("Back").assertHasClickAction().performClick()
        assertEquals(true, returned)
    }

    @Test fun noticesNeverMovePlayOrTempo() = checkNoticePositions(1f)

    @Test fun noticesNeverMovePlayOrTempoAtLargeFont() = checkNoticePositions(2f)

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun noticesNeverMovePlayOrTempoInLandscape() = checkNoticePositions(1f)

    private fun checkNoticePositions(fontScale: Float) {
        val speaker = mutableStateOf(false)
        val scoringNote = mutableStateOf<String?>(null)
        val message = mutableStateOf<String?>(null)
        val progress = mutableStateOf<String?>(null)
        val summary = mutableStateOf<List<String>?>(null)
        var landscape = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                MaterialTheme {
                    PracticeContent(
                        lesson,
                        LessonPreferences(),
                        PracticeView.FALLING_NOTES,
                        false,
                        80,
                        { 0.0 },
                        onChange = {},
                        onTempo = {},
                        onView = {},
                        onPlayStop = {},
                        onBack = {},
                        scoring = true,
                        onScoring = {},
                        speakerNoteShown = speaker.value,
                        scoringNote = scoringNote.value,
                        message = message.value,
                        progress = progress.value,
                        runSummary = summary.value,
                    )
                }
            }
        }

        fun positions() =
            listOf(
                compose.onNodeWithText("Play").fetchSemanticsNode().let { it.positionInRoot to it.size },
                compose.onNodeWithContentDescription("Tempo").fetchSemanticsNode().let { it.positionInRoot to it.size },
                compose.onNodeWithText("Practice options").fetchSemanticsNode().let { it.positionInRoot to it.size },
            )
        compose.onNodeWithText("Play").assertIsDisplayed()
        compose.onNodeWithContentDescription("Tempo").assertIsDisplayed()
        val hidden = positions()
        compose.onNodeWithText(SPEAKER_NOTE).assertDoesNotExist()
        SCORING_NOTICES.forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        PLAYBACK_NOTICES.forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.runOnIdle { speaker.value = true }
        compose.onNodeWithText(SPEAKER_NOTE).assertExists()
        assertEquals("Headphones note must not move controls", hidden, positions())
        for (notice in SCORING_NOTICES) {
            compose.runOnIdle { scoringNote.value = notice }
            assertEquals("Scoring notice: $notice", hidden, positions())
        }
        for (notice in PLAYBACK_NOTICES) {
            compose.runOnIdle { message.value = notice }
            assertEquals("Playback notice: $notice", hidden, positions())
        }
        compose.runOnIdle {
            progress.value = "Loop 2/4, next +5 → 85 BPM"
            summary.value = listOf("86% in window (62% green) · 3 missed · 2 extras")
        }
        assertEquals("Progress and asynchronous summary must not move controls", hidden, positions())
        compose.runOnIdle {
            speaker.value = false
            scoringNote.value = null
            message.value = null
            progress.value = null
            summary.value = null
        }
        assertEquals("Hiding notices must not move controls", hidden, positions())
        compose.onNodeWithText(SPEAKER_NOTE).assertDoesNotExist()
        compose.runOnIdle { speaker.value = true }
        compose.onNodeWithText(SPEAKER_NOTE).performScrollTo().assertIsDisplayed()
        val variant =
            if (landscape) {
                "landscape"
            } else if (fontScale > 1f) {
                "large-font"
            } else {
                "portrait"
            }
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-headphones-shown-$variant.png")
        val shownPositions = positions()
        compose.runOnIdle { speaker.value = false }
        compose.onNodeWithText(SPEAKER_NOTE).assertDoesNotExist()
        assertEquals("Hiding at a scrolled position must also be stable", shownPositions, positions())
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-headphones-hidden-$variant.png")
    }

    @Test fun portrait() {
        screen()
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-portrait.png")
    }

    @Test fun trainerProgressIsVisible() {
        screen(trainer = true, progress = "Loop 2/4, next +5 → 85 BPM")
        compose.onNodeWithText("80 BPM · Loop 2/4, next +5 → 85 BPM").assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-trainer-progress.png")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun landscape() {
        screen(PracticeView.SHEET)
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-landscape.png")
    }

    @Test fun everyControlAndTipsRemainReachable() {
        screen(trainer = true)
        compose.onNodeWithText("+5").performClick()
        assertEquals(85, latest.tempo)
        compose.onNodeWithText("Practice options").performClick()
        compose.onNodeWithText("Target BPM: 120").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Counting").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Description and tips").performScrollTo().performClick()
        compose.onNodeWithText(lesson.manifest.description).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Hide description and tips").performScrollTo().performClick()
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-xxhdpi")
    fun landscapeOptions() {
        screen(trainer = true)
        compose.onNodeWithText("Practice options").performScrollTo().performClick()
        compose.onNodeWithText("Target BPM: 120").performScrollTo().assertIsDisplayed()
        compose.onRoot().captureRoboImage("src/testDebug/screenshots/practice-trainer-landscape.png")
    }
}
