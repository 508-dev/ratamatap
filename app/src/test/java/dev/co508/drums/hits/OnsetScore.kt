package dev.co508.drums.hits

import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Reference onsets of a recorded take (docs/hit-detection.md, "Pad fixtures"):
 * the strokes a detector must find, and "don't care" spots where reporting an
 * onset or not are both acceptable (a faint bounce, a flat flam's second
 * stroke, a sound that isn't a stroke).
 */
class ReferenceOnsets(
    val onsetsMillis: DoubleArray,
    val dontCareMillis: DoubleArray,
) {
    companion object {
        /** Lines of `time_ms,onset|dontcare`; `#` starts a comment. */
        fun read(file: File): ReferenceOnsets {
            val onsets = mutableListOf<Double>()
            val dontCare = mutableListOf<Double>()
            file.readLines().map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.forEach { line ->
                val (t, kind) = line.split(',')
                when (kind.trim()) {
                    "onset" -> onsets += t.toDouble()
                    "dontcare" -> dontCare += t.toDouble()
                    else -> error("unknown kind in $line")
                }
            }
            return ReferenceOnsets(onsets.toDoubleArray(), dontCare.toDoubleArray())
        }
    }
}

/** How a detector's onsets compare with a take's references. */
data class OnsetScore(
    val references: Int,
    val found: Int,
    val falsePositives: Int,
    /** Detection minus reference, ms, for each found stroke. */
    val errorsMillis: List<Double>,
    val missedMillis: List<Double>,
    val falseMillis: List<Double>,
) {
    val recall: Double get() = if (references == 0) 1.0 else found.toDouble() / references
    val precision: Double get() = if (found + falsePositives == 0) 1.0 else found.toDouble() / (found + falsePositives)
    val meanErrorMillis: Double get() = errorsMillis.average()
    val spreadMillis: Double get() {
        val m = meanErrorMillis
        return sqrt(errorsMillis.sumOf { (it - m) * (it - m) } / maxOf(1, errorsMillis.size - 1))
    }

    /** The 95th percentile of |error − mean|. */
    val p95DeviationMillis: Double get() {
        val m = meanErrorMillis
        val d = errorsMillis.map { abs(it - m) }.sorted()
        return if (d.isEmpty()) 0.0 else d[((d.size - 1) * 0.95).toInt()]
    }

    override fun toString() =
        "recall %d/%d (%.1f%%) precision %.1f%% (%d false) timing mean %+.2f ms sd %.2f p95 %.2f".format(
            found,
            references,
            100 * recall,
            100 * precision,
            falsePositives,
            if (errorsMillis.isEmpty()) 0.0 else meanErrorMillis,
            if (errorsMillis.size < 2) 0.0 else spreadMillis,
            p95DeviationMillis,
        )

    companion object {
        /**
         * Matches each reference with the nearest unused detection within
         * [toleranceMillis], in time order. Detections near a "don't care" spot
         * are ignored; every other unmatched detection is a false positive.
         */
        fun of(
            detectedMillis: List<Double>,
            refs: ReferenceOnsets,
            toleranceMillis: Double = 10.0,
            ignoreBeforeMillis: Double = 0.0,
        ): OnsetScore {
            val detections = detectedMillis.filter { it >= ignoreBeforeMillis }.sorted()
            val used = BooleanArray(detections.size)
            val errors = mutableListOf<Double>()
            val missed = mutableListOf<Double>()
            val onsets = refs.onsetsMillis.filter { it >= ignoreBeforeMillis }
            for (r in onsets) {
                var best = -1
                for (i in detections.indices) {
                    if (used[i] || abs(detections[i] - r) > toleranceMillis) continue
                    if (best < 0 || abs(detections[i] - r) < abs(detections[best] - r)) best = i
                }
                if (best < 0) {
                    missed += r
                } else {
                    used[best] = true
                    errors += detections[best] - r
                }
            }
            val falses =
                detections.indices
                    .filter { !used[it] }
                    .map { detections[it] }
                    .filter { d -> refs.dontCareMillis.none { abs(it - d) <= toleranceMillis } }
            return OnsetScore(onsets.size, errors.size, falses.size, errors, missed, falses)
        }
    }
}

/** Runs [detector] over a whole take in 192-frame blocks (as the app captures) and returns onsets in ms. */
fun detectMillis(
    samples: FloatArray,
    sampleRate: Int,
    detector: OnsetDetector = OnsetDetector(sampleRate),
): List<Double> {
    val out = mutableListOf<Double>()
    var offset = 0
    while (offset < samples.size) {
        val n = minOf(192, samples.size - offset)
        detector.process(samples, offset, n, offset.toLong()) { frame, _ -> out += frame * 1000.0 / sampleRate }
        offset += n
    }
    return out
}
