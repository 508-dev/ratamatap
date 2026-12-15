package dev.co508.drums.hits

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Receives onsets from an [OnsetDetector], on the thread that called [OnsetDetector.process]. */
fun interface OnsetSink {
    /**
     * A stick hit started at input [frame] (fractional: sub-sample precision).
     * [levelDb] is the hit's peak short-term power in dBFS (a full-scale sine is
     * −3 dB), for diagnostics now and accent detection later.
     */
    fun onset(
        frame: Double,
        levelDb: Float,
    )
}

/**
 * Finds the onsets of stick hits in a mono microphone stream. See DECISIONS.md,
 * "Onsets: A Rise Gate, An Adaptive Floor And A Constant Fraction".
 *
 * Streaming and allocation-free: [process] takes blocks of any size, in order,
 * on one thread. Each sample is high-passed (room rumble, voices and handling
 * noise live low, and a stick's attack is sharpest high), squared and smoothed
 * into a fast power envelope. A hit is **triggered** when that envelope
 *
 * - clears the noise floor by [Config.noiseMarginDb],
 * - and has risen by [Config.riseDb] above the loudest moment of a short window
 *   just before ([Config.riseDelayMillis], [Config.riseWindowMillis]).
 *
 * The rise test is what lets a hit 25 ms after the last one (32nds at 300 BPM)
 * or a flam's main note 12 ms after its grace note trigger on top of the
 * previous hit's tail, while a ringing tail or a room reflection never does:
 * tails only fall. After a trigger the detector stays deaf until
 * [Config.minGapMillis] has passed and the envelope is falling, so one hit
 * gives one onset. Hits closer together than that merge into one.
 *
 * The onset time is then **refined** from a short history of the filtered
 * signal, with a constant-fraction rule: the moment a centred power envelope
 * first reaches [Config.fraction] of the way from the local pre-hit level to
 * the hit's peak, interpolated between samples. A constant fraction makes the
 * timing independent of how hard the pad was hit; a fixed threshold would put
 * soft hits late.
 *
 * Finally, two checks. An onset with no **body**, no rise in a 300–1500 Hz
 * band ([Config.bodyRiseDb]), is dropped: a stick always sets a pad or drum
 * ringing there, room ticks and whine don't. And an onset far quieter than the
 * recent hits ([Config.relativeGateDb]) is dropped. Both were tuned on real pad
 * recordings (DECISIONS.md, "Pad Recordings Retuned The Detector").
 *
 * The noise floor is minimum statistics: the quietest moment of a medium
 * envelope in each [Config.floorBlockMillis] block. It drops at once, but after
 * a warm-up it rises at most [Config.floorRiseDbPerSecond], and not at all
 * within [Config.floorHoldMillis] of a hit, so continuous playing or a ringing
 * drum can't drag it up into the hits. Exact zeros (a capture starting) are
 * not a floor: the detector arms only once real input has been measured.
 */
class OnsetDetector(
    val sampleRate: Int,
    val config: Config = Config(),
) {
    data class Config(
        val highPassHz: Double = 2000.0,
        /** Cascaded second-order sections: 2 is 24 dB per octave. */
        val highPassSections: Int = 2,
        val fastMillis: Double = 0.5,
        val floorEnvelopeMillis: Double = 5.0,
        /** The rise is measured against the loudest moment of a window ending this long ago… */
        val riseDelayMillis: Double = 2.0,
        /** …and lasting this long. A window, not a point, so a tail's beating partials don't count as a rise. */
        val riseWindowMillis: Double = 3.0,
        val riseDb: Double = 8.0,
        val noiseMarginDb: Double = 12.0,
        /**
         * An absolute floor under the adaptive one, dBFS: only a guard. It used to
         * be −70, which real pads on a Sony proved far too high: soft strokes peak
         * at −80 to −90 above 2 kHz over a −97 floor (docs/hit-detection.md).
         */
        val minLevelDb: Double = -120.0,
        val minGapMillis: Double = 5.0,
        val maxAttackMillis: Double = 4.0,
        val preOnsetMillis: Double = 3.0,
        val floorBlockMillis: Double = 20.0,
        val floorRiseDbPerSecond: Double = 2.0,
        /** The floor doesn't rise at all within this long of a hit: a ringing drum isn't the room. */
        val floorHoldMillis: Double = 250.0,
        val warmUpMillis: Double = 300.0,
        val windowMillis: Double = 0.5,
        val fraction: Double = 0.05,
        /**
         * Onsets this far below the loudest recent hit are ignored: room ticks and
         * electrical whine bursts, not playing. A ghost note is about 15 dB under an accent.
         */
        val relativeGateDb: Double = 30.0,
        /** How fast the loudest recent hit is forgotten, so playing can get softer. */
        val loudestDecayDbPerSecond: Double = 3.0,
        /** Tones to notch out before anything else: speaker mode's click and its harmonics. */
        val notchHz: List<Double> = emptyList(),
        val notchQ: Double = 6.0,
        /**
         * The body check: a stick on a pad or drum always sets its body ringing
         * (real pads: mostly 50–500 Hz), while room ticks, electrical whine and a
         * stick's tip clicking are high-frequency only. An onset is reported only
         * if the [bodyLowHz]–[bodyHighHz] band rises at least this much, from the
         * loudest moment [bodyGapMillis]…[bodyGapMillis] + [bodyWindowMillis]
         * before it to the peak in the [bodyAfterMillis] after. The band starts at
         * 300 Hz, two sections steep, so heavy rumble can't mask it. Null turns it
         * off (speaker mode, whose click sits in that band).
         */
        val bodyRiseDb: Double? = 6.0,
        /**
         * The body check's threshold within [bodyBusyMillis] of the last reported
         * onset, when the body band may still ring from it and a soft stroke on
         * top rises less.
         */
        val bodyRiseBusyDb: Double = 1.0,
        val bodyBusyMillis: Double = 300.0,
        val bodyLowHz: Double = 300.0,
        val bodyHighHz: Double = 1500.0,
        /** Second-order sections of each of the body band's high- and low-pass filters. */
        val bodySections: Int = 2,
        val bodyEnvelopeMillis: Double = 1.5,
        val bodyAfterMillis: Double = 4.0,
        val bodyGapMillis: Double = 2.0,
        val bodyWindowMillis: Double = 4.0,
    )

    private fun frames(millis: Double): Int = max(1, (millis * sampleRate / 1000.0).roundToInt())

    private val filters =
        Array(config.highPassSections) { Biquad.highPass(sampleRate, config.highPassHz) } +
            config.notchHz.filter { it < sampleRate / 2.0 }.map { Biquad.notch(sampleRate, it, config.notchQ) }
    private val bodyFilters =
        Array(config.bodySections) { Biquad.highPass(sampleRate, config.bodyLowHz) } +
            Array(config.bodySections) { Biquad.lowPass(sampleRate, config.bodyHighHz) }
    private val bodyAfter = frames(config.bodyAfterMillis)
    private val bodyGap = frames(config.bodyGapMillis)
    private val bodyWindow = frames(config.bodyWindowMillis)
    private val bodyHistory =
        DoubleArray(powerOfTwoAtLeast(bodyAfter + bodyGap + bodyWindow + frames(config.maxAttackMillis) + frames(4.0)))
    private val bodyMask = bodyHistory.size - 1L
    private val bodyCoefficient = 1 - exp(-1000.0 / (config.bodyEnvelopeMillis * sampleRate))
    private val bodyRatio = config.bodyRiseDb?.let { power(it) }
    private val bodyBusyRatio = power(config.bodyRiseBusyDb)
    private val bodyBusy = frames(config.bodyBusyMillis)
    private var lastReported = Long.MIN_VALUE / 2
    private var body = 0.0

    // An onset waiting for its body check: its frame (NaN when none) and peak power.
    private var pendingFrame = Double.NaN
    private var pendingPeak = 0.0
    private var silentUntil = Long.MIN_VALUE / 2

    private val window = max(2, frames(config.windowMillis) / 2 * 2)
    private val half = window / 2
    private val subBlock = frames(SUB_BLOCK_MILLIS)
    private val riseFirst = frames(config.riseDelayMillis + config.riseWindowMillis)
    private val riseLast = frames(config.riseDelayMillis)
    private val minGap = frames(config.minGapMillis)
    private val maxAttack = frames(config.maxAttackMillis)
    private val preOnset = frames(config.preOnsetMillis)
    private val blockLength = frames(config.floorBlockMillis)
    private val warmUp = frames(config.warmUpMillis)
    private val floorHold = frames(config.floorHoldMillis)

    private val history = FloatArray(powerOfTwoAtLeast(preOnset + maxAttack + 4 * window + frames(2.0)))
    private val historyMask = history.size - 1L
    private val envelope = DoubleArray(history.size)

    // The fast envelope's maximum in each sub-block, for the rise reference.
    private val subMax = DoubleArray(powerOfTwoAtLeast(riseFirst / subBlock + 4))
    private val subMask = subMax.size - 1L
    private var currentSubMax = 0.0

    private val fastCoefficient = 1 - exp(-1000.0 / (config.fastMillis * sampleRate))
    private val floorCoefficient = 1 - exp(-1000.0 / (config.floorEnvelopeMillis * sampleRate))
    private val riseRatio = power(config.riseDb)
    private val noiseRatio = power(config.noiseMarginDb)
    private val minPower = power(config.minLevelDb)
    private val floorRisePerBlock = power(config.floorRiseDbPerSecond * config.floorBlockMillis / 1000.0)

    private var expectedFrame = Long.MIN_VALUE
    private var validFrom = 0L
    private var fast = 0.0
    private var slow = 0.0
    private var blockMin = Double.POSITIVE_INFINITY
    private var blockCount = 0
    private var floor = Double.NaN
    private var state = ARMED
    private var triggerFrame = 0L
    private var peak = 0.0
    private var peakFrame = 0L
    private var lastTrigger = Long.MIN_VALUE / 2
    private var loudestDb = Double.NEGATIVE_INFINITY
    private var loudestFrame = 0.0

    /** The noise floor in dBFS, or NaN while warming up. Updated per block, readable from any thread. */
    @Volatile
    var noiseFloorDb = Float.NaN
        private set

    /** The loudest fast-envelope power in the last processed block, in dBFS. */
    @Volatile
    var blockPeakDb = Float.NEGATIVE_INFINITY
        private set

    @Volatile
    var onsetCount = 0L
        private set

    /** Onsets ignored for being far quieter than the recent hits ([Config.relativeGateDb]). */
    @Volatile
    var quietOnsetCount = 0L
        private set

    /** Onsets ignored for having no body: no low-band rise ([Config.bodyRiseDb]). */
    @Volatile
    var bodilessOnsetCount = 0L
        private set

    /**
     * Analyses [count] samples of [samples] from [offset]; the first is input
     * frame [firstFrame]. Blocks should follow on; a gap (or the first call)
     * restarts the envelopes but keeps the noise floor once warmed up.
     */
    fun process(
        samples: FloatArray,
        offset: Int,
        count: Int,
        firstFrame: Long,
        sink: OnsetSink,
    ) {
        if (firstFrame != expectedFrame) restart(firstFrame)
        var blockPeak = 0.0
        for (i in 0 until count) {
            val frame = firstFrame + i
            var y = samples[offset + i].toDouble()
            for (f in filters) y = f.process(y)
            history[(frame and historyMask).toInt()] = y.toFloat()
            val p = y * y
            fast += fastCoefficient * (p - fast)
            slow += floorCoefficient * (p - slow)
            if (fast > blockPeak) blockPeak = fast
            var b = samples[offset + i].toDouble()
            for (f in bodyFilters) b = f.process(b)
            body += bodyCoefficient * (b * b - body)
            bodyHistory[(frame and bodyMask).toInt()] = body
            if (!pendingFrame.isNaN() && frame >= pendingFrame.toLong() + bodyAfter) decide(sink)
            trackSubBlocks(frame)
            trackFloor(frame)
            val reference = riseReference(frame)
            when (state) {
                ARMED ->
                    if (!floor.isNaN() &&
                        fast > max(minPower, floor * noiseRatio) &&
                        fast > riseRatio * reference &&
                        frame - lastTrigger >= minGap
                    ) {
                        state = TRIGGERED
                        triggerFrame = frame
                        peak = fast
                        peakFrame = frame
                    }
                TRIGGERED -> {
                    if (fast > peak) {
                        peak = fast
                        peakFrame = frame
                    }
                    val fell = fast < peak * 0.5 && frame - peakFrame >= half
                    if (fell || frame - triggerFrame >= maxAttack) {
                        refine(frame)
                        lastTrigger = triggerFrame
                        state = REFRACTORY
                    }
                }
                else ->
                    if (frame - lastTrigger >= minGap && fast <= reference) state = ARMED
            }
        }
        expectedFrame = firstFrame + count
        blockPeakDb = decibels(blockPeak)
    }

    /** Forgets everything, including the noise floor. */
    fun reset() {
        expectedFrame = Long.MIN_VALUE
        pendingFrame = Double.NaN
        loudestDb = Double.NEGATIVE_INFINITY
        floor = Double.NaN
        noiseFloorDb = Float.NaN
        for (f in filters) f.reset()
    }

    private fun restart(firstFrame: Long) {
        validFrom = firstFrame
        fast = 0.0
        slow = 0.0
        blockMin = Double.POSITIVE_INFINITY
        blockCount = 0
        currentSubMax = 0.0
        state = ARMED
        lastTrigger = Long.MIN_VALUE / 2
        body = 0.0
        pendingFrame = Double.NaN
        lastReported = Long.MIN_VALUE / 2
        for (f in filters) f.reset()
        for (f in bodyFilters) f.reset()
    }

    private fun trackSubBlocks(frame: Long) {
        if (fast > currentSubMax) currentSubMax = fast
        if ((frame + 1) % subBlock == 0L) {
            subMax[((frame / subBlock) and subMask).toInt()] = currentSubMax
            currentSubMax = 0.0
        }
    }

    /**
     * The loudest fast envelope in the completed sub-blocks within
     * [frame − riseFirst, frame − riseLast], or [fast] itself (no rise) until
     * there is such history.
     */
    private fun riseReference(frame: Long): Double {
        val first = Math.floorDiv(frame - riseFirst, subBlock.toLong())
        val last = Math.floorDiv(frame - riseLast + 1, subBlock.toLong()) - 1
        if (first * subBlock < validFrom || last < first) return fast
        var reference = 0.0
        for (j in first..last) {
            val m = subMax[(j and subMask).toInt()]
            if (m > reference) reference = m
        }
        return reference
    }

    private fun trackFloor(frame: Long) {
        if (slow < blockMin) blockMin = slow
        if (++blockCount < blockLength) return
        if (blockMin < DIGITAL_SILENCE) {
            // A capture just starting delivers exact zeros: not a noise floor. Arm
            // only once real input has been measured, or its arrival is a "hit".
            silentUntil = frame
            floor = Double.NaN
            noiseFloorDb = Float.NaN
            blockMin = Double.POSITIVE_INFINITY
            blockCount = 0
            return
        }
        val sinceStart = frame - max(validFrom, silentUntil)
        // The first blocks hold the envelopes and filters settling from zero.
        if (sinceStart >= 2 * blockLength) {
            floor =
                when {
                    floor.isNaN() || sinceStart < warmUp || blockMin < floor -> blockMin
                    state != ARMED || frame - lastTrigger < floorHold -> floor
                    else -> min(blockMin, floor * floorRisePerBlock)
                }
            floor = max(floor, MIN_FLOOR)
            noiseFloorDb = decibels(floor)
        }
        blockMin = Double.POSITIVE_INFINITY
        blockCount = 0
    }

    /**
     * Constant-fraction onset of the hit triggered at [triggerFrame], from the
     * filtered history up to [now]. It is reported once its body check can be
     * made, [Config.bodyAfterMillis] later ([decide]).
     */
    private fun refine(now: Long) {
        val start = max(triggerFrame - preOnset, validFrom + half)
        val end = now - half + 1 // The last centre whose window lies within the history.
        val n = (end - start + 1).toInt()
        if (n < 2) return hold(triggerFrame.toDouble(), peak)
        var sum = 0.0
        for (j in start - half until start + half) sum += square(j)
        var top = 0
        for (k in 0 until n) {
            // envelope[k]: mean power over [start + k − half, start + k + half).
            envelope[k] = sum / window
            if (envelope[k] > envelope[top]) top = k
            val i = start + k
            if (k < n - 1) sum += square(i + half) - square(i - half)
        }
        var base = envelope[top]
        for (k in 0..top) if (envelope[k] < base) base = envelope[k]
        val level = base + config.fraction * (envelope[top] - base)
        // Walk back from the peak to where the hit began: the start of the
        // above-level stretch, bridging dips shorter than a window. Merged hits
        // (a flat flam) then report their first sound, not a dip between them.
        var k = top
        var quiet = 0
        var i = top - 1
        while (i >= 0 && quiet < window) {
            if (envelope[i] >= level) {
                k = i
                quiet = 0
            } else {
                quiet++
            }
            i--
        }
        val crossing =
            if (k == 0) {
                start.toDouble()
            } else {
                val below = envelope[k - 1]
                (start + k - 1) + (level - below) / (envelope[k] - below)
            }
        // A step in power reaches the fraction (0.5 − fraction) windows early in a centred mean.
        hold(crossing + window * (0.5 - config.fraction), envelope[top])
    }

    private fun hold(
        frame: Double,
        peakPower: Double,
    ) {
        pendingFrame = frame
        pendingPeak = peakPower
    }

    /** The pending onset's body check, then the loudness gate. */
    private fun decide(sink: OnsetSink) {
        val frame = pendingFrame
        pendingFrame = Double.NaN
        val strict = bodyRatio
        if (strict != null) {
            val at = frame.toLong()
            val ratio = if (at - lastReported < bodyBusy) bodyBusyRatio else strict
            var after = 0.0
            for (j in at..at + bodyAfter) after = max(after, bodyHistory[(j and bodyMask).toInt()])
            var before = 0.0
            for (j in max(validFrom, at - bodyGap - bodyWindow)..at - bodyGap) {
                before = max(before, bodyHistory[(j and bodyMask).toInt()])
            }
            if (after < ratio * before) {
                bodilessOnsetCount++
                // It mustn't hold off a real hit just after it.
                lastTrigger = Long.MIN_VALUE / 2
                return
            }
        }
        // A quiet (gated) onset mustn't hold off a real hit just after it either.
        if (emit(frame, pendingPeak, sink)) lastReported = frame.toLong() else lastTrigger = Long.MIN_VALUE / 2
    }

    /** The loudest recent hit's level, forgotten at [Config.loudestDecayDbPerSecond]; −∞ before any. */
    private fun recentLoudest(frame: Double): Double =
        loudestDb - config.loudestDecayDbPerSecond * (frame - loudestFrame) / sampleRate

    private fun emit(
        frame: Double,
        peakPower: Double,
        sink: OnsetSink,
    ): Boolean {
        val level = decibels(peakPower).toDouble()
        val loudest = recentLoudest(frame)
        if (level < loudest - config.relativeGateDb) {
            quietOnsetCount++
            return false
        }
        if (level >= loudest) {
            loudestDb = level
            loudestFrame = frame
        }
        onsetCount++
        sink.onset(frame, level.toFloat())
        return true
    }

    private fun square(frame: Long): Double {
        val y = history[(frame and historyMask).toInt()].toDouble()
        return y * y
    }

    private companion object {
        const val ARMED = 0
        const val TRIGGERED = 1
        const val REFRACTORY = 2
        const val MIN_FLOOR = 1e-14

        /** Below about −120 dBFS in the band: exact zeros, not a room. */
        const val DIGITAL_SILENCE = 1e-12
        const val SUB_BLOCK_MILLIS = 0.5

        fun power(db: Double): Double = 10.0.pow(db / 10.0)

        fun decibels(power: Double): Float = (10.0 * log10(max(power, 1e-20))).toFloat()

        fun powerOfTwoAtLeast(n: Int): Int {
            var size = 1
            while (size < n) size *= 2
            return size
        }
    }
}
