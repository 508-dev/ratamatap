package dev.co508.drums.ui.practice

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import dev.co508.drums.settings.SETTINGS_WRITE_ERROR

/** Measure all possible messages even when hidden; alpha alone would leave them in TalkBack. */
@Composable
internal fun ReservedPracticeText(
    text: String?,
    alternatives: List<String>,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    Box(modifier) {
        alternatives.forEach { candidate ->
            Text(candidate, Modifier.alpha(0f).clearAndSetSemantics {}, style = style)
        }
        Text(
            text ?: alternatives.first(),
            if (text == null) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier,
            style = style,
            color = color,
        )
    }
}

internal const val MIC_PERMISSION_NOTE = "Scoring needs the microphone. Practice works without it."
internal const val MIC_UNAVAILABLE_NOTE = "Couldn't open the microphone; this run isn't scored."
internal const val UNCALIBRATED_NOTE = "This output isn't calibrated: Settings → Calibrate hit timing."
internal val SCORING_NOTICES = listOf(MIC_PERMISSION_NOTE, MIC_UNAVAILABLE_NOTE, UNCALIBRATED_NOTE)

internal const val UNPLUGGED_MESSAGE = "Playback stopped: headphones disconnected."
internal const val RECOVERY_MESSAGE = "Playback stopped: audio recovery failed. Press Play to try again."
internal const val FOCUS_MESSAGE = "Playback stopped: a call or another player took audio focus."
internal const val PLAY_UNAVAILABLE_MESSAGE = "Playback isn't available right now (a call in progress?)"
internal val PLAYBACK_NOTICES =
    listOf(
        UNPLUGGED_MESSAGE,
        RECOVERY_MESSAGE,
        FOCUS_MESSAGE,
        PLAY_UNAVAILABLE_MESSAGE,
        SETTINGS_WRITE_ERROR,
    )

internal const val STOP_TO_CHANGE_NOTE = "Stop to change count-in, loop, lead hand or trainer setup."
internal const val LOOP_TRAINER_NOTE = "Turn on Loop to use the speed trainer."
