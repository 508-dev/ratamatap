# Pad recordings, Sony Xperia 10 VII, 2026-12-15

Real practice-pad takes recorded by the maintainer with the app's debug
**Record** tool (docs/hit-detection.md, "Recording pad fixtures"), for the
onset-detector fixture tests (`PadTakesTest`).

**License: CC0 1.0.** These are the maintainer's own recordings, dedicated to
the public domain (https://creativecommons.org/publicdomain/zero/1.0/).

## Capture

- Sony XQ-FE72, Android 16, built-in mic, `UNPROCESSED` source, 48 kHz float,
  no voice effects. The click went to wired headphones (route
  "wired headset (h2w)"), so the mic heard only the pad and the room.
- The phone was on the stand by the pad, about 0.5–1.5 m away.
- Each take begins with about 100 ms of digital silence: the capture
  starting, kept on purpose.

## Stored form

The files are mono 16-bit WAV at **24 kHz**, resampled from the 48 kHz
captures with a linear-phase polyphase filter, to keep the repository light
(5 MB instead of 12). The tests upsample them back to 48 kHz
(`upsample2x`). A pad has almost no energy above 12 kHz: its hits are
−77 to −82 dB there. Run on the 48 kHz originals and on these round-tripped
files, the detector found identical onsets in every take, within 0.07 ms
(0.19 ms at worst, in the 32nds). `room-30s` keeps its first 20 s, including
the clatter and the quiet ticks.

| File | What was played |
| --- | --- |
| `singles-80` | Single strokes (RLRL) in 8ths at 80 BPM, medium volume |
| `dynamics-100` | 8ths at 100 BPM, a crescendo from the softest strokes to accents |
| `accents-ghosts-100` | Paradiddles in 16ths at 100 BPM, accents and ghost notes |
| `32nds-150` | Single strokes as fast as stayed clean, about 10.5 a second |
| `flams-90` | 8 flams, then 8 flat flams, on quarters at 90 BPM |
| `drags-90` | Open drags at 90 BPM |
| `room-30s` | No playing and no click: the room alone |

## Reference onsets

Each `<take>.csv` lists `time_ms,onset` (a stroke the detector must find) or
`time_ms,dontcare` (a real sound that isn't clearly a stroke: reporting it or
not are both fine). They were made offline from the 48 kHz originals,
independently of the app's detector:

1. **Candidates.** The signal is split into three bands (150–700 Hz,
   0.7–2 kHz and 2–8 kHz, causal 4th-order band-pass), each with a 1 ms
   power envelope in dB. A candidate is a peak, at least 6 ms from the next,
   where some band has risen at least 9 dB above its loudest moment 3–10 ms
   earlier, and stands at least 12 dB (18 dB in the noisier low band) above
   that band's 300 ms running 10th-percentile floor.
2. **Timing.** On the waveform high-passed at 100 Hz (2nd order, zero
   phase), an AIC change-point picker (Maeda 1985) finds where noise turns
   into signal. It searches from 10 ms before the candidate (and at least
   4 ms after the previous onset) up to the stroke's largest peak within
   15 ms.
3. **Classification**, on the same high-passed waveform:
   - **onset:** the peak in the 5 ms after the onset is at least 6 dB above
     the peak in the 1–12 ms before it, *and* at least 12 dB above the take's
     noise peak level (the 20th percentile of 10 ms window peaks)
   - **don't care:** at least 3 dB and 8 dB respectively
   - **rejected:** anything less
4. **Checks.** Every waveform peak 18 dB above the noise must have an onset
   0–12 ms before it, unless it is the ring of a stroke just before.
   Intervals that broke the played pattern were inspected by eye. The live
   detector's onsets (logged on the phone at capture) were compared too.
5. **Judged by eye, overriding the rule:**
   - the clatter's three transients in `room-30s`: don't care, not strokes
   - two flat flams' second attacks in `flams-90` (about 9 ms after the
     first): don't care, since scoring treats grace notes as optional
   - the end-of-take stroke in `flams-90` that runs into handling noise:
     don't care

   Each file's header notes its own special cases.

The playing didn't follow the click grid closely, especially in the 32nds
and drags, so the references come from the audio alone. The click grid was
only used to check intervals.
