package dev.co508.drums.hits

import dev.co508.drums.scoring.SpeakerMode
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

/**
 * The onset detector on real practice-pad takes (#28): the maintainer's
 * recordings in src/test/resources/hits/pad-2026-12-15-sony (CC0), scored
 * against reference onsets made offline (its README.md). Each take pins the
 * tuned detector's recall, false positives and timing, a little below what it
 * measured, so a change that makes real playing worse fails here.
 */
class PadTakesTest {
    private val dir = File("src/test/resources/hits/pad-2026-12-15-sony")

    /** The minimum strokes found, the most false positives, and timing bounds (ms). */
    private data class Pin(
        val found: Int,
        val falsePositives: Int,
        val maxAbsMeanMillis: Double = 0.3,
        val maxSpreadMillis: Double = 0.6,
    )

    private fun score(take: String): OnsetScore {
        val wav = WavFile.read(File(dir, "$take.wav"))
        check(wav.sampleRate == 24_000)
        val samples = upsample2x(wav.samples)
        return OnsetScore.of(detectMillis(samples, 48_000), ReferenceOnsets.read(File(dir, "$take.csv")))
    }

    private fun check(
        take: String,
        pin: Pin,
    ) {
        val s = score(take)
        println(
            "%-20s %s missed=%s false=%s".format(
                take,
                s,
                s.missedMillis.map {
                    it.toInt()
                },
                s.falseMillis.map { it.toInt() },
            ),
        )
        assertTrue("$take: $s", s.found >= pin.found)
        assertTrue("$take: $s", s.falsePositives <= pin.falsePositives)
        if (s.errorsMillis.size >= 2) {
            assertTrue("$take timing: $s", abs(s.meanErrorMillis) <= pin.maxAbsMeanMillis)
            assertTrue("$take timing: $s", s.spreadMillis <= pin.maxSpreadMillis)
        }
    }

    // Pins: found / false positives as measured (docs/hit-detection.md), found rounded down a stroke.
    @Test fun singles() = check("singles-80", Pin(found = 39, falsePositives = 0))

    @Test fun dynamics() = check("dynamics-100", Pin(found = 40, falsePositives = 0))

    @Test fun accentsAndGhostNotes() = check("accents-ghosts-100", Pin(found = 82, falsePositives = 0))

    @Test fun fastSingles() = check("32nds-150", Pin(found = 131, falsePositives = 1))

    @Test fun flams() = check("flams-90", Pin(found = 23, falsePositives = 0, maxSpreadMillis = 0.8))

    @Test fun drags() = check("drags-90", Pin(found = 57, falsePositives = 0))

    /** 20 s of the room alone, with a clatter in it: no false strokes, the clatter's noisy tail included. */
    @Test fun roomAlone() = check("room-30s", Pin(found = 0, falsePositives = 0))

    /** Speaker mode's detector (steeper filter, notches, no body check) on the same takes, all together. */
    @Test
    fun speakerModeDetector() {
        var found = 0
        var falsePositives = 0
        for (take in listOf(
            "singles-80",
            "dynamics-100",
            "accents-ghosts-100",
            "32nds-150",
            "flams-90",
            "drags-90",
            "room-30s",
        )) {
            val samples = upsample2x(WavFile.read(File(dir, "$take.wav")).samples)
            val s =
                OnsetScore.of(
                    detectMillis(samples, 48_000, OnsetDetector(48_000, SpeakerMode.DETECTOR)),
                    ReferenceOnsets.read(File(dir, "$take.csv")),
                )
            found += s.found
            falsePositives += s.falsePositives
        }
        println("speaker mode: found $found of 395, $falsePositives false")
        // Measured 372 and 6. Main's absolute minimum level found 130.
        assertTrue("found $found", found >= 368)
        assertTrue("false $falsePositives", falsePositives <= 7)
    }

    @Test
    fun `the capture's opening digital silence isn't a noise floor`() {
        // As every take starts: 100 ms of exact zeros, then the room.
        val s = SyntheticSignals(48_000, seconds = 1.0, seed = 61)
        s.whiteNoise(-80.0, fromSeconds = 0.1)
        assertTrue(detect(s.toFloats()).isEmpty())
    }
}
