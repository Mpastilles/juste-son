# Measurement and correction method: technical description

This is the English version of [methode-de-mesure.md](methode-de-mesure.md) (French, reference version).

This document is intended for sound engineers and acousticians who want to judge what Juste son measures,
how reliably, and what the correction can and cannot achieve. All figures come from the code of
version 1.0.0-rc8 or from measurements taken on a test device; the "Sources in the code" section
indicates where to check them. Notation: decimal point, dBFS = digital level relative to full scale,
"1/N oct" = smoothing with a window of 1/N octave.

## 1. Summary

- The app measures the **magnitude response** of a loudspeaker (or a car head unit) in its room, at the
  listening position, using a 20 Hz–20 kHz exponential sine sweep played by the phone and picked up by
  its microphone.
- It computes the energy average of 5 to 9 weighted measurement points (6 in a car) around the listening
  position.
- It computes a parametric EQ (at most 2 shelves + 10 peaking filters) that brings this average closer to
  a target curve (−0.8 dB/octave slope by default), cutting peaks rather than filling dips.
- Without microphone calibration, the correction is limited to **40 Hz–5 kHz** (raised to the speaker's
  low-frequency cutoff if that is higher). With a calibration file, the band extends to 20 Hz–20 kHz.
  In both cases, it is reduced to the frequencies where **all** points have a signal-to-noise ratio (SNR)
  of at least 20 dB (reliable band, sections 3.2 and 5.3).
- The correction is applied to all the phone's sound through the Android `DynamicsProcessing` effect on
  session 0: 32 constant-gain bands in an 8,192-point FFT, about 170 to 186 ms of latency.
  Some phones refuse this FFT: the correction is then less precise below 400 Hz (section 6.6).
- It does not correct phase, timing, or off-axis response; it does not fill room cancellations; it does
  not know the absolute level (no dB SPL); and it does not measure headphones or earphones (a measurement
  made on a coupler is imported instead).

## 2. Measurement chain

### 2.1 Test signal

| Parameter | Value | Note |
| --- | --- | --- |
| Type | Exponential sine sweep (Farina) | phase φ(t) = 2π·f₁·T/ln(f₂/f₁)·(e^(t·ln(f₂/f₁)/T) − 1) |
| Band | 20 Hz → 20 kHz | i.e. 9.97 octaves, about 0.60 s per octave |
| Sampling rate | 48 kHz | playback and capture requested at 48 kHz |
| Duration of one sweep | 6 s | 50 ms raised-cosine fades at the start and end |
| Level | −18 dBFS peak (default) | i.e. −21 dBFS RMS for a sine |
| Sweeps per point | 3, or 4 after a point with a tight SNR (D47) | separated by 1.5 s of silence |
| Channel | mono | a stereo speaker receives the same signal on both channels |

Sequence for one point, in the played signal: 1 s of silence (waking the Bluetooth A2DP link), 2 s of
silence for the background noise, sweep 1, 1.5 s of silence, sweep 2, and so on up to the last sweep,
0.5 s of waiting (room tail), 1.5 s of silence for the background noise afterwards. That makes 26 s of
playback with 3 sweeps, 33.5 s with 4 (18.5 s with the 2 sweeps used before D47). Recording starts
0.25 s before playback and continues 2 s after its end (latency searched up to 2 s): 28.25 s or
35.75 s in total.

**Number of sweeps** (decision D47, `dsp/SweepCount.kt`): 3 by default. The next point plays 4 if the SNR
of **one** sweep of the previous point (minimum over 100 Hz–5 kHz, `sweepSnrDb` field) is less than 3 dB
above what 3 sweeps need (18.2 dB, see 3.1), i.e. below 21.2 dB; it goes back to 3 as soon as a point
has enough margin. Each new measurement starts again at 3. Justification of the margin in the code: on
the real measurements of one session (19/12, same room, same level), this SNR varies from 19.7 to
29.4 dB from one point to the next. The sweep level is **never** raised to gain SNR: the test Bose
speaker already compresses at −12 dBFS (section 10), and a louder sweep would trade a refused point for
a wrong one.

The −18 dBFS level (rather than −12 dBFS as in the initial specification) was chosen after the sprint 1
linearity test, which showed compression by the test speaker at −12 dBFS (see section 10). In
verification measurements, the sweep is played louder by the amount by which the correction lowers the
level (negative input gain), with a ceiling of −6 dBFS, so that the speaker receives the same level as
at calibration time.

The app never changes the system volume: the acoustic level depends on the volume set by the user
(see 9.6).

### 2.2 Playback and capture

- **Playback**: streaming `AudioTrack`, 32-bit float, mono, 48 kHz, usage `USAGE_MEDIA` /
  `CONTENT_TYPE_MUSIC`. The sound therefore goes through the music output mixer, like music, then
  through any Bluetooth encoding.
- **Microphone source**: `UNPROCESSED` if the phone declares `PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED`,
  otherwise `VOICE_RECOGNITION`. The source actually used is logged.
- **Format**: 32-bit float if the phone accepts it, otherwise 16-bit PCM; mono, 48 kHz.
- **Capture effects**: if `AutomaticGainControl`, `NoiseSuppressor` or `AcousticEchoCanceler` exist on
  the capture session, the app creates and disables them; the list of those actually disabled is logged.
  An effect that is present but cannot be disabled is flagged in the log, without blocking.
- **Microphone selection**: the app does not select an input device (no call to `setPreferredDevice`).
  It captures whatever Android routes by default, which in practice is the built-in microphone; it
  neither checks nor logs the identity of the microphone used.
- **Correction during measurement**: during a calibration measurement, the current correction is bypassed
  (all bands and the input gain at 0 dB, the effect kept running so as not to change the latency);
  during a verification measurement, it is active.

### 2.3 Deconvolution

Method (decision D11): regularized spectral division rather than convolution with the classic Farina
inverse filter.

- H(f) = Y(f)·X*(f) / (|X(f)|² + ε), where X is the emitted sweep and Y the recorded excerpt.
- ε = 10⁻⁴ × mean power of the sweep in its band (relative regularization, i.e. −40 dB).
- The result is multiplied by a **minimum-phase** band template (obtained by cepstrum): gain 1 from
  20 Hz to 20 kHz, cosine transition over half an octave below 20 Hz and up to Nyquist above, floor at
  −120 dB. The minimum phase avoids pre-ringing before the peak, which would be cut by the window and
  would distort the bass.
- Each excerpt covers 0.1 s before the expected position of the sweep, the whole searched latency (2 s),
  the sweep (6 s) and 0.5 s of response: 8.6 s, i.e. a 2¹⁹-point FFT. The sweeps are deconvolved two
  at a time, each pair in a single FFT (real part and imaginary part); a remaining sweep is done alone. The edges of the excerpt receive a 10 ms fade.
- The decision log (D11, in French) reports, in simulation, an error below 0.1 dB from 25 Hz to 19 kHz
  with the minimum phase, against 0.6 dB below 30 Hz without it.

With an exponential sweep, harmonic distortion products fall before the peak of the linear response:
about 0.6 s before it for the 2nd harmonic with a 6 s sweep. They stay outside the extraction window
(40 ms before the peak). The measurement therefore rejects harmonic distortion but does not quantify it.

### 2.4 Peak detection and windowing

- The peak of each sweep is first searched on its own, from −50 ms to +2 s around its expected position
  without latency. The **reference** is the clear sweep (prominence ≥ 20 dB) whose relative position is
  shared, within ±0.1 s, by the most sweeps; if tied, the clearest one. The peaks of the others are then
  searched within ±0.1 s of that position. Finding behind the rule (test phone, 20/12): a renegotiation of
  the Bluetooth link during sweep 3 of 4 delayed the sound; before, the whole point was declared
  `NO_SIGNAL` (prominence 12.9 dB) although the other sweeps were clean.
- **Prominence**: ratio (dB) between the square of the peak and the mean power of the response before it
  (up to 5 ms before the peak). A sweep below 20 dB is **illegible**. From 3 sweeps, a single illegible
  sweep counts as the sweep set aside of D47 (3.3): it leaves the average and the others must all agree.
  Otherwise (no clear sweep, one illegible sweep out of 2, or more than one), the point is declared
  `NO_SIGNAL`. Latency and rate are then measured on the legible sweeps.
  Justification in the code: for noise alone, the maximum of 10⁵ Gaussian samples lies about 14 dB above
  their RMS value.
- **Impulse response window**: 500 ms in total, including 40 ms before the peak (fade-in over the first
  10 ms, then 30 ms flat), with a cosine fade-out over the last 20 % (100 ms). The 30 ms flat before the
  peak absorb the spreading of the response when the Bluetooth playback rate varies (see 2.5).
- The 500 ms window keeps the direct sound, the reflections and the start of the reverberation: it is a
  room response, not a quasi-anechoic measurement. The corresponding resolution is 2 Hz.

### 2.5 Latency and rate offset

- **Latency**: position of the peak of sweep 1 minus its expected position, the reference instant being
  the recording index at which `play()` was called. This instant is a lower bound: the logged latency
  includes the output and input buffers, the Bluetooth link, the processing block of the correction
  effect if it is running, and the acoustic path. It does not need to be known in advance.
- **Rate between sweeps** (`cadence` field of the log): measured delay between the peak of sweep 1 and
  those of the following ones, compared with their nominal spacings (7.5 s per sweep, i.e. 360,000
  samples) by least squares, expressed in ppm. The delay
  is refined to a fraction of a sample by the phase slope of the cross-spectrum of the two responses
  (2,048-point Hann window, 200 Hz–8 kHz). Sign: positive if the recording is longer than expected
  (slower playback or faster capture).
- **Compensation**: the code can deconvolve with a sweep stretched by the same factor, but this
  compensation is **disabled** by default (`compensateDrift = false`). Reason given in the code: it is
  only correct for a constant frequency offset, whereas real Bluetooth measurements show a rate that
  varies during the measurement; the widened window before the peak is enough to keep the magnitude
  exact. The `compensée=false` field of the log (`compensée` = compensated) records this.
- **Distortion** (`déformation=… ms`, `déformation` = warping): for each sweep after the first, the
  relative delay at high frequencies (4–10 kHz) minus the relative delay at mid frequencies
  (300 Hz–1 kHz). Close to 0 if the rate stayed constant during the sweeps; different from 0 if it
  varied.
- **Phone clock probe** (diagnostic only): the playback rate and the capture rate are estimated
  separately from the Android timestamps (`AudioTrack.getTimestamp`, `AudioRecord.getTimestamp`)
  compared with the monotonic clock, by least squares, and referred to the nearest standard sample rate
  (the playback position may be counted at 44.1 kHz over A2DP). If these two rates are within a few ppm
  while the offset between sweeps is thousands of ppm, the offset comes from downstream of the phone
  (Bluetooth link or speaker). Playback underruns are also recorded:
  those between the start of the first sweep and the end of the last one give an `AVERTISSEMENT` line in the log,
  with their number and the sweep hit (`UnderrunWatch`). They do not refuse the point by themselves; the
  deviation between sweeps (3.3) remains the check.

### 2.6 Response computation

1. FFT of each windowed response (zero-padded to at least 65,536 points), power per bin, brought
   onto a logarithmic grid of **1/48 octave from 20 Hz to 20 kHz** (479 points): each point receives the
   **average power of its whole cell** (±1/96 octave), so that every bin counts in the smoothing that
   follows (D64). Where the cell is narrower than a bin (0.73 Hz, hence below about 50 Hz), this amounts to
   an interpolation, with no step between the two cases. No weighting (Z).
2. **Energy** average of the kept sweeps (average of the powers, not of the dB): all of them, or all but
   one disturbed sweep (section 3.3).
3. Normalization: the curve is shifted so that the mean of the dB over **500 Hz–2 kHz** is 0 dB. The
   distance to the speaker and the volume therefore do not matter.
4. If a microphone calibration is stored, it is subtracted at each frequency, then the curve is
   renormalized over 500 Hz–2 kHz (section 7).

The curve of a point is kept unsmoothed; smoothing is applied afterwards depending on the use
(section 5).

## 3. Validity checks for a point

A point is accepted if it shows none of the problems below. Any problem makes the point "Point to redo"; only
accepted points enter the average.

| Problem | Criterion | Band | Blocking |
| --- | --- | --- | --- |
| `NO_SIGNAL` | peak prominence < 20 dB | — | yes |
| `CLIPPING` | captured sample peak > −3 dBFS (from 0.2 s before sweep 1 to 0.5 s after the end of the last one) | wideband | yes |
| `LOW_SNR` | SNR per frequency (1/6 oct) of the average, referred to 2 sweeps (3.1), < 20 dB at any point | 100 Hz–5 kHz | yes |
| `SWEEPS_MISMATCH` | difference between two kept sweeps > tolerance (see 3.3) | correction band | yes |
| `GAIN_MOVED` | background noise before and after the sweeps differing by more than 1 dB, in either direction | 500 Hz–8 kHz | yes |

### 3.1 SNR per frequency

The SNR is not computed wideband on the raw signal (the former 40 dB criterion of the specification was
abandoned, decision D23, in French) but **after deconvolution, frequency by frequency**:

- The noise spectral density is estimated by Welch's method (8,192-point segments, Hann, 50 % overlap)
  over the 2 s before sweep 1 and over the 1.5 s after the last sweep; the louder of the two is kept at
  each frequency.
- This noise is passed through the same inverse filter and the same window as the response: expected
  power Σw² · S(f) · |G(f)|². The response is therefore compared with the noise it actually contains.
- Response and noise are smoothed at 1/6 octave before the difference is taken.
- The reported SNR is the **minimum** over 100 Hz–5 kHz, together with its frequency. The code justifies
  the minimum rather than the median: the correction needs all the frequencies of the band.
- Order of magnitude given by the code: at 20 dB, the noise is 0.1 times the response in amplitude, i.e.
  at worst 0.8 dB of error on an isolated bin, and less than 0.4 dB after 1/6-octave smoothing and
  averaging of two sweeps.
- **Credit for averaging** (D47): averaging N sweeps divides the noise power in the estimate by N; its
  SNR is that of one sweep + 10·log10(N). As the 20 dB threshold was set for the average of 2 sweeps,
  the SNR checked (and logged as `rsbMin`) is that of one sweep + 10·log10(N/2), N being the number of
  **kept** sweeps: +1.8 dB with 3, +3.0 dB with 4, 0 with 2. The guaranteed accuracy is the same as
  before D47; one sweep needs 18.2 dB with 3 sweeps, 17.0 dB with 4. The power bias of the noise
  (+0.04 dB at 20 dB, 3.2) does not shrink with averaging but stays below 0.1 dB at 17 dB. The same SNR
  is used for the reliable band (3.2). The tolerance between sweeps (3.3) compares two single sweeps:
  it keeps the SNR of one sweep.

Limitation: this SNR assumes stationary noise. A brief noise during a sweep (door, voice) does not appear
in the background-noise estimate; if it is loud enough, it is detected by the difference between sweeps.

### 3.2 Reliable band

The "reliable band" of a point is the band around 1 kHz where the SNR (1/6 oct) reaches 20 dB, on the
1/48-octave grid, crossing the narrow dips of the sound described below. It is logged (`bandeFiable=`, i.e.
reliable band, `creux=`, i.e. dips) and passed on with the result of the point. Between 40 and 100 Hz, and
above 5 kHz, an SNR below 20 dB does not reject the point: it **reduces the correction band** (section 5.3).
The `LOW_SNR` check guarantees 20 dB over 100 Hz–5 kHz, crossed dips excepted, for any accepted point; the
restriction in practice therefore concerns only the bass below 100 Hz and, with a calibration, the treble
above 5 kHz.

**Crossed dips of the sound (D54).** Walking out from 1 kHz, when the SNR falls below 20 dB, the band carries
on beyond if all three conditions hold (`ReliableBand.pointBand`): the gap is at most 5/12 octave (1/3 before D65) between the
reliable frequencies on each side; the noise, smoothed to 1/3 octave (wider than the dip, so that the smoothing
does not invent a rise), does not exceed its level at both edges by more than 3 dB; at most two dips on each side
of 1 kHz. The SNR then falls because **the sound** dips (room cancellation at that seat), not because the noise
rises: measuring the point again would not change it. The dip is stored (`PointAnalysis.reliableGapsHz`), does
not count for `LOW_SNR`, and is never corrected (5.3). Before D54 the band stopped at the first dip: on the
measurements of the Bose of 19 and 21/12, a cancellation near 90 Hz at a single seat cut the whole bass below
100 Hz for the entire measurement, although the points were reliable from 45 to 80 Hz, and had that point
refused several times as "too noisy". Prototype and figures: `MethodPrototypeTest`; tests `SoundDipTest`.

If the SNR does not reach 20 dB even at 1 kHz, the band is undefined in the analysis; the result passed
on is then 100 Hz–5 kHz (the only band the `LOW_SNR` check targets). Such a point is in any case rejected
by `LOW_SNR`.

Bias corrected by this rule: where the noise is not at least 20 dB below the response, it adds to it in
power and the measured level is **overestimated** (+0.04 dB at 20 dB SNR, +0.4 dB at 10 dB, +3 dB at
0 dB). Without the restriction, the EQ would mistake this excess for a peak and cut wrongly.

**Display (D51).** The per-frequency SNR of each point (`PointResult.snrByFreqDb`) is kept; its minimum over
the points used (`BandExplanation.worstMargin`) is saved with the profile, rounded down to 0.1 dB so that a
margin under 20 dB stays under. Since the kept band is the intersection of the reliable bands (5.3), it is
exactly the band around 1 kHz where this minimum reaches 20 dB, crossed dips excepted (D54): the Result and Profile screens draw
the measured sound, the noise placed under it by this margin (`BandChartView`), and name the cause of each limit
(`BandExplanation.lowCause`, `highCause`): speaker cutoff, noise, or microphone (base band without a
calibration, or range of the calibration file). This chart never takes part in the calculation.
The margin of each point is saved too (D53, `Correction.pointMarginsDb`): the "Details" window draws it as thin
lines, and the card names the point that sets a limit through its noise, with the limit the noise of the other
points would give without it (`BandExplanation.lowLimiter`, `highLimiter`). The rule stays the smallest margin:
noise adds energy at each point (a bias the average does not remove), inflates the spread between points and
may affect only one point (passing noise).

### 3.3 Difference between sweeps

The sweeps of a given point should differ only by noise. Their difference is checked **pair by
pair**, **at the
resolution used by the correction computation** (1/12 octave below 300 Hz, 1/3 above) and **in the
correction band only** (40 Hz–5 kHz without calibration, 20 Hz–20 kHz with).

Tolerance at frequency f, for curves smoothed at 1/N octave and a local SNR R (at the same resolution):

  tolerance = base + 2 × 20·log10(1 + k·10^(−R/20)), with k = 3/√(2·L)

where L is the number of independent bins in the smoothing window (bandwidth × 0.5 s, at least 1; all of them are really averaged since D64). The
base is 1 dB up to 5 kHz and 3 dB above. The noise term covers 99.7 % of cases (3 standard deviations).
In practice, according to the code and D23: about 1 dB above 300 Hz, and 1.8 to 2.1 dB around
100–160 Hz for an SNR of 23 to 27 dB.

Above the correction band (up to 16 kHz), the difference is computed at 1/3 octave and only logged, with
a warning if it exceeds the treble tolerance. The code cites real differences of up to 3.7 dB at 1/6
octave around 13–16 kHz with an SNR ≥ 40 dB, while the core stayed below 0.9 dB: wavelengths of 2 to
7 cm, which a millimetre-scale movement changes.

**Sweep set aside** (D47, `PointAnalyzer.keptSweeps`): from 3 sweeps, if a pair exceeds its tolerance but
removing **one** sweep makes all the remaining pairs respect it, that sweep is set aside and the point
is kept with the average of the others (the best removal if several work). A brief noise (door, voice)
only hits one sweep; the others, which agree, tell which one. At most one sweep is set aside: the kept
sweeps stay a majority. Otherwise the point is refused, as with 2 sweeps, where nothing tells which one
is right. The tolerances are taken on the SNR of the average of **all** the legible sweeps: a disturbed sweep
only raises this average slightly, which makes the tolerance slightly stricter, never looser. The log
gives the kept sweeps (`sweepsGardés=1,3/3`); the reported difference (`écartSweeps`) is the worst
between kept sweeps.

### 3.4 Microphone gain check

The background-noise level before and after the sweeps is compared in the 500 Hz–8 kHz band (above the
rumble, where the microphone's own noise dominates, which follows its gain). A difference of more than
1 dB, in either direction, signals a gain that has moved or an external noise that has appeared: point
rejected.

### 3.5 Preliminary level check (linearity test)

Before the measurement, a screen plays 1 kHz at −24 dBFS then at −12 dBFS (2 s each, after 1.5 s of
silence). The captured level is read by projection onto 1 kHz (40 ms blocks, Hann), which rejects noise
outside about 38 Hz around 1 kHz.

| Verdict | Main condition |
| --- | --- |
| Linear microphone | captured difference of 12 dB ± 0.5 dB |
| Limiter detected | difference outside tolerance, or level drift of more than 0.5 dB during a tone |
| Sound too quiet | low tone less than 20 dB above the noise (or 1 kHz not detected) |
| Sound too loud (clipping) | captured peak above −3 dBFS |
| Inconclusive measurement | 1 kHz that does not stop between the tones, inconsistent difference, irregular level (> 1.5 dB) |

Derived advice: "raise the volume" if the loud tone is captured below −36 dBFS, "lower it" above
−12 dBFS. A limiter detected with a difference of at least 11 dB is judged slight and non-blocking: the
measurement is then made with the sweep at −18 dBFS. Below 11 dB, the volume must be lowered and the
check redone. This test does not distinguish a microphone limiter from compression by the speaker: it
sees the entire chain.

### 3.6 Volume check between points (non-blocking)

Normalization (2.6) removes the absolute level of each point: a volume changed between two points does
not shift the level of the average, but it can change its shape (speaker processing that depends on the
volume, different SNR). To spot it, the app keeps the **raw level** of each point: the mean of the dB of
the response (average of the sweeps) over 500 Hz–2 kHz **before** normalization, i.e. the value that
normalization subtracts. It is taken before the microphone calibration. It does not depend on the level
of the played sweep (the inverse filter is computed from the played sweep); it follows the downstream
volume and, slightly, the distance.

- **Rule**: deviation = raw level of the point − reference level of the valid points of the session
  (accepted, weight > 0, known level). Warning if |deviation| > **3 dB**. Reference: from 3 points on (the
  point included), the **median of all**, which a faulty point cannot shift; with 2 points, the other point
  (the median of the two would halve the deviation); a single point, no check. Validated on the test
  phone: two points at the same volume (−16.5 and −17.1 dB), a third one 6.9 dB louder → only the latter
  warns (with the median of the other points only, the two normal points warned as well).
- **Threshold**: 3 dB, beyond the variation caused by moving the phone alone (about 1 to 2 dB). On the
  test phone: ±1 dB from one point to the next at the same volume, a 12 dB jump when the volume had been
  changed (10.1).
- **Display**: under the status of the measured or selected point ("This point is x dB louder / quieter
  than the others…"); on the result screen, one line if at least one point used exceeds the threshold
  (same rule, on the points used).
- **Effect**: none. The point stays accepted and the correction computation is unchanged; the user
  decides whether to redo the points at the same volume. The raw level and the deviation appear in the
  logs.
- **"The volume did not change"**: a point nearer or further from the speaker can exceed 3 dB without
  any volume change. This button, under the warning of the point or of the result, hides it for the
  points concerned (`PointEntry.volumeConfirmed`, `MeasureSession.confirmVolume`); redoing a point clears
  its confirmation. It changes nothing in the computation.
- **Refused points** (clipping, insufficient SNR): the message never advises changing the volume for that
  point alone. Make the room quiet and redo the point; if the volume really needs changing, change it and
  start the whole measurement again, level check included.

## 4. Multiple measurement points

| Mode | Points | Main position | Minimum to see the result |
| --- | --- | --- | --- |
| Room | 5 to 9 (7 by default): center, left, right, front, back, higher, lower, then two diagonals | center, weight 2 | 3 valid points |
| Car | 6: 3 at the driver's seat, 3 at the passenger's | center of each seat, weight 2 | 2 valid points |

- **Fixed weights** (D52): 2 for the main seat, 1 for the other points, so that two measurements of the same
  place are computed the same way. In Expert mode, an option of the measurement setup screen (`ExpertSettings`, `AppMode`, D55) allows 0.5, 1 or 2 per
  point. The weights used are saved with the profile (`Correction.pointWeights`) and the verification
  measurement takes them back (`MeasureSession.restoreWeights`): "before" and "after" are averaged alike.
- Each point is first normalized (500 Hz–2 kHz), then the points are averaged in **energy**, weighted:
  10·log10(Σwₖ·10^(Lₖ/10) / Σwₖ).
- **Standard deviation between points**: computed on the dB of the curves smoothed at 1/6 octave,
  weighted. It is displayed as a zone around the average. Where it exceeds **6 dB**, the target
  correction is set to 0 dB at that frequency (with a weight reduced to 0.3): such a large spread
  signals a position-dependent phenomenon (interference dip) that a single EQ cannot correct everywhere.
- The project decisions (D24, in French) require placing the phone on a stable stand, at ear height: on
  a stand, two measurements at the same point agreed to 0.31 dB RMS; hand-held, to 1.9 dB RMS with
  differences of up to 6.3 dB.

## 5. From measurement to correction

### 5.1 Intermediate curves

| Curve | Smoothing | Use |
| --- | --- | --- |
| Displayed average | 1/6 octave, renormalized | graph, verification, before/after difference of the verification |
| Average for computation | 1/12 octave below 300 Hz, 1/3 above, renormalized | sole input of the EQ computation |
| Standard deviation | on 1/6-octave curves | spread zone, deactivation beyond 6 dB |

Smoothing is a power average over a centered rectangular window of 1/N octave.

### 5.2 Target curves

All are normalized over 500 Hz–2 kHz like the measurement.

| Target | Shape | Use |
| --- | --- | --- |
| Room (default) | −0.8 dB per octave around 1 kHz (+4.5 dB at 20 Hz, −3.5 dB at 20 kHz) | speaker in a room |
| Car | +6 dB below 100 Hz (6/(1+(f/100)⁴)), then −1 dB per octave above 2 kHz | cabin |
| Flat | 0 dB | check |

The choice of the room slope follows from the fidelity principle (D30, in French): aim for the sound of
neutral speakers in a good room. These values are marked "provisional" in the decision log (D13).
The Harman targets (in-ear 2019, over-ear 2018, with or without bass boost) and the diffuse-field
target, taken from AutoEq, apply only to imported earphone and headphone profiles.

### 5.3 Correction band and low-frequency cutoff

- Nominal band: **40 Hz–5 kHz** without calibration, **20 Hz–20 kHz** with (all points must be
  calibrated; a single uncalibrated point brings it back to 40 Hz–5 kHz).
- **Speaker low-frequency cutoff**: on the normalized average, if the bottom of the corrected band is
  more than 10 dB below the 500 Hz–2 kHz reference, the grid is walked up to the first
  frequency that goes back above −10 dB; the cutoff is the previous frequency. The search stops at
  200 Hz. Walking up from the bottom avoids mistaking an upper-bass room dip for a cutoff. The search
  starts at the bottom of the band, not at 20 Hz (D46): below it the curve is only noise, which could invent
  a cutoff or hide one. One exception (D66): if the bottom of the band is still above −10 dB, the cutoff is
  searched up to one octave lower, provided the curve then stays below −10 dB over half an octave. Noise cannot
  invent it (it only raises the curve), and a room dip is narrower. The boost ramp (5.4) then starts at that
  cutoff; the correction is still held flat below the band (5.7).
- **Reliable band**: the nominal band is first reduced to the intersection of the reliable bands (3.2)
  of all the points used (weight > 0): low edge = maximum of the low edges, high edge = minimum of the
  high edges. It is enough for one point to be noisy in the bass for the correction to stop there, since
  the energy average inherits its overestimation. If the intersection is less than one octave (high ≤
  2 × low), the app falls back to 100 Hz–5 kHz limited to the nominal band and displays it; this case
  cannot occur with accepted points (3.2). When the band is reduced, the result screen says so.
- **Crossed dips (D54)**: the dips of all points (3.2) are merged, bounded to the retained band
  (`ReliableBand.intersect`, `Result.gaps`), then passed to the EQ (`EqDesignConfig.excludedHz`). In a dip the EQ
  is held flat as outside the data of an imported file: target deviation 0 at full weight, no bell placed, and
  the dip is left out of the broad trend and of the before/after deviations, in the calculation as in the
  verification measurement (`DefaultVerificationAnalyzer.rmsToTarget`). A dip of a single point is partly
  filled in the average by the other points; leaving it uncorrected avoids correcting a frequency where one
  point is unreliable, and an EQ should not fill a cancellation anyway. The dips are stored with the profile
  (`gap=`, `pointGap=` per point) and reused when the target changes; the Result and Profile screens grey them
  and name the seat concerned. As the displayed curve is the average of the points, it may show no dip
  there, and even rise; the text on the screen says so.
- Useful band = [max(low edge of the retained band, cutoff), high edge of the retained band]. This is
  where the correction is targeted, where the before/after difference is evaluated, and it is the
  non-greyed zone of the graphs (result, profile, verification).
- The retained band (before cutoff) and whether the microphone was calibrated are stored with the
  profile: a later change of target (D35) redoes the computation in the same band. Profiles saved before
  this rule do not have this information and are recomputed on the nominal band, as at their creation.
- Log (`JusteSon/Measure`): `bandeBase` (base band), `bandesFiables` (reliable bands) per point,
  `bandeRetenue` (retained band), `coupureBasse` (low cutoff) and `bandeCorrigée` (correction band) at
  each computation.

### 5.4 Target correction

At each frequency, error e = target − measurement, then:

| Zone | Target correction | Weight |
| --- | --- | --- |
| outside the corrected band (reliable band, calibration range) | 0 dB | 1 (D46) |
| inside the band, below the low-frequency cutoff | 0 dB, no amplification | 0.05 |
| standard deviation between points > 6 dB | 0 dB | 0.3 |
| peak (e < 0) | max(e, −12 dB) | 1 |
| dip (e > 0) | min(e, one-octave trend of e, local boost ceiling) | 1 |

- The **one-octave trend** (mean of the dB of the error, computed in the useful band only) prevents
  filling a narrow dip: only a broad deficit is compensated.
- **Local boost ceiling**: 0 dB at the low-frequency cutoff, increasing linearly in octaves up to +6 dB
  one octave above (ramp), then +6 dB.
- Below the low-frequency cutoff, the correction is not allowed to amplify: any amplification there is
  penalized with a weight of 30, and a final check guarantees at most 0.05 dB of amplification (placing
  a low shelf at the cutoff, then reducing the boosts as a last resort).

### 5.5 Filters and optimization

- RBJ biquad filters (Audio EQ Cookbook), minimum phase, at 48 kHz: one low shelf (starting at the
  cutoff, or 105 Hz without a cutoff; Q between 0.5 and 1; at the cutoff only if a cutoff is detected),
  one high shelf (starting at 8 kHz, brought back into the band: it is therefore placed around 5 kHz at
  most without calibration; only if the band rises above 2 kHz), then up to **10 peaking filters**.
- Greedy placement: each peaking filter is placed on the largest remaining error (if that error exceeds
  the **1 dB tolerance**), then all the filters are re-optimized by Levenberg–Marquardt (parameters:
  ln f, gain, ln Q) on the 1/48-octave grid. A peaking filter that does not improve the cost by at least
  1 % is not kept; a final pruning removes those that have become useless.
- Limits: cut down to **−12 dB**, boost up to **+6 dB** (including cumulatively, penalized beyond);
  Q from 0.5 to 10; above 500 Hz, **Q ≤ 2** (broad corrections only); a peaking filter that amplifies has
  **Q ≤ 1.5** and its center is above the cutoff ramp.
- Regularization (cost added to the residual): about 3 × |gain| per cut, 10 × |gain| per boost (boosts
  cost more), and a cost of **30** per dB for two filters of opposite signs that are close (less than
  about half an octave apart) and would fight each other. Each filter keeps the sign chosen when it was
  placed.
- The 6 dB boost ceiling is a default value of the computation; it is not adjustable in the V1
  interface.

### 5.6 Preamp, intensity and displayed difference

- **Preamp**: the opposite of the maximum of the cumulative filter response over the whole 20 Hz–20 kHz
  grid, rounded up to the next tenth of a dB in absolute value (for example −1.9 dB for a maximum of
  1.83 dB). No net gain is therefore applied at any frequency; the correction lowers the average level.
- **Intensity** (0–100 % slider): filter gains and preamp multiplied by the intensity.
- **Before/after difference of the computation**: RMS value of (target − measurement) and of
  (target − measurement − correction) over the useful band, excluding frequencies with standard
  deviation > 6 dB, **after removal of the mean difference** (a level offset is not an error), on the
  curve smoothed for the computation. This is a prediction on the biquad filter curve, not yet on what
  Android does (section 6).

### 5.7 Residual outside the band

Outside the corrected band (reliable band, calibration range), the target correction is zero **with full
weight** (D46): the computation holds the curve flat there just as it follows the target inside the band,
no peaking filter is placed there and the displayed differences do not count it (`EqDesigner.kt`,
`covered`). Before D46 this weight was 0.05: a peaking filter placed at the edge of the band spilled over
freely (example: band 99 Hz–5 kHz, bass at −4 dB, +2.8 dB at 80 Hz and −1.5 dB up to 20 kHz).

A filter has a slope: a correction placed right at the edge of the band still spills a little beyond it
(in the example: +1.4 dB at 80 Hz, +0.4 dB at 60 Hz, −0.1 dB at 10 kHz; in-band difference 0.77 dB
instead of 0.57). That is the price of not correcting where nothing reliable was measured. On the real
measurements of the test speaker (band 50 Hz–5 kHz), the bass is unchanged and the high shelf, which
spilled ±1 dB above 5 kHz, stays below 0.2 dB there (comparison made on 2026-12-20 on the development
recordings, not versioned; the example above is the `EqDesignerTest` test).

## 6. Application in Android

### 6.1 Effect used

- `DynamicsProcessing` on **session 0** (output mix): the correction applies to all the phone's music
  sound, before it is sent to the device (hence before Bluetooth encoding).
- Configuration: variant `VARIANT_FAVOR_FREQUENCY_RESOLUTION`, 2 channels, pre-EQ only (multiband
  compressor, post-EQ and limiter disabled), **same EQ on both channels** (no separate left/right
  correction).
- **32 bands** (fixed number, so that the effect can be updated in place without recreating it). There were 64 up to
  1.0.0-rc4; a Pixel 8 Pro (Android 17) kept only 32 of them, with the default block duration (D79).
- After creating it, the app **reads the effect back** (block duration and bands of the first channel) and warns if the
  phone did not keep the requested settings (`EffectReadback.problem`, `EqEngine.checkApplied`).
- Imposed block duration: 153.6 ms, hence an FFT of **8,192 points at 44.1 and 48 kHz**, and 16,384
  points at 88.2 and 96 kHz. The API's default duration (10 ms) would give 512 points, i.e. 94 Hz per
  bin at 48 kHz, unusable in the bass.
- Added latency ≈ one FFT size: about 186 ms at 44.1 kHz, 171 ms at 48 kHz (decision D26, in French:
  accuracy favored over latency; a slight picture/sound offset in video is accepted).

### 6.2 AOSP behavior as modeled by the app

According to the reading of the AOSP code recorded in the code (`DynamicsProcessingMapper`): FFT
processing with 50 % overlap, square-root-Hann analysis and synthesis windows; each band applies a
**constant real factor** (band gain × input gain) to all FFT bins up to its upper cutoff frequency,
without interpolation between bands. The bins beyond the last band do not receive the input gain, hence
a last band that goes up to fs/2.

Consequence: the realized response is a staircase of gains, smoothed over about one bin by the window
kernel (±1.5 bins), with a bin of 5.86 Hz at 48 kHz and 5.38 Hz at 44.1 kHz. Since the factor is real,
the applied phase is zero per block: **on the phone, the correction is not minimum phase**, unlike the
computed biquads (section 9.4).

### 6.3 Converting filters to bands

1. Fine partition: one bin per segment up to 500 Hz, then segments of 1/48 octave.
2. Merging of the neighboring segments that cost the least to join (Ward's criterion, weighted by the
   logarithmic width and by the importance: 1 over 35 Hz–6 kHz, 0.05 elsewhere), down to 32 bands. The
   bands concentrate where the correction varies.
3. Optimization of the band gains (Levenberg–Marquardt, in dB, bounds −40 / +24 dB, at most 25
   iterations) so that the modeled response matches that of the filters on a 1/48-octave grid from 10 Hz
   to 20 kHz (weight 1 over 35 Hz–6 kHz, 0.2 elsewhere).
4. **Input gain** = min(0, preamp, −(realized maximum + 0.05 dB) rounded to the tenth): the maximum of
   the realized response is searched at each bin and half-bin up to 20 kHz, so that no frequency
   exceeds 0 dB.

### 6.4 Residual conversion error

The conversion is not exact: a narrow peaking filter in the bass (for example Q 10 at 50 Hz, i.e. 5 Hz of
bandwidth) is finer than the resolution of the effect. The decision log (D26) gives, for a demanding room
profile at 44.1 kHz, the RMS error of the model over 40–300 Hz as a function of block size:

| Block duration | RMS error 40–300 Hz |
| --- | --- |
| 12 ms | 1.73 dB |
| 23 ms | 1.52 dB |
| 46 ms | 0.97 dB |
| 93 ms | 0.61 dB |
| 186 ms (chosen) | 0.46 dB |

This table was computed with 64 bands. On two rooms measured on 2026-12-26, 32 bands instead of 64 raise the error over
40 Hz–5 kHz from 0.16–0.17 to 0.31 dB, and over 40–300 Hz from 0.21–0.23 to 0.33–0.34 dB (D79).

This model ignores spurious components (time aliasing, modulation at the block rate), assumed to be small
as long as the gains vary smoothly from one bin to the next. It also assumes that the manufacturer has
not replaced the AOSP implementation of the effect.

### 6.5 Mixer rate and per-device switching

- The conversion depends on the actual rate of the output mixer, read via
  `AudioTrack.getNativeOutputSampleRate(STREAM_MUSIC)` (48 kHz if unknown). On the test phone: 44.1 kHz
  over A2DP, 48 kHz on the built-in speaker. A 44.1-versus-48 kHz error would shift all band edges by
  about 9 %.
- Each output (Bluetooth device, speaker, wired) has its own profile, or none. At each output change,
  the output and its rate are re-read several times within 3 s; the bands are recomputed for the rate
  found, and the effect moves to the new setting through a fade of about 200 ms (one step per half FFT
  block of the effect, i.e. 3 steps about 90 ms apart, linear interpolation in dB; D63). A device without a profile never receives another device's profile, nor any
  effect at all (D48): the effect only exists while the current output has a correction to apply. It is
  released as soon as the sound moves to an output without a correction, and created flat then brought to
  the setting by the fade when it comes back to a corrected output (`eq/EqEngine.kt`,
  `GlobalEffectPolicy`).
- Just after a connection, the rate read may still be that of the previous output; the delayed re-reads
  correct this case. A codec change without reconnection is seen only at the next event (uncertainty
  documented in `OutputWatcher`).

### 6.6 Phones limited to a short block (D82)

A Pixel 8 Pro (Android 17) brings any block duration down to 10 ms, i.e. 94 Hz per bin at 48 kHz. Gains that differ from one bin to the
next then hardly correct the bass and create spurious tones. The app asks the phone when it starts (`EffectLimits`), without any list
of models. If the long block is refused, the correction is shared (`SplitEqMapper`):

- **Bass**: the classic Android equalizer, 5 fixed bands (60, 230, 910, 3,600 and 14,000 Hz, Q 0.96, whole-dB levels). Only those at
  60 and 230 Hz are used, and only to cut: raising a band would lower the whole volume.
- **Below about 400 Hz**, `DynamicsProcessing` applies a single gain. It joins the fine correction over one octave, then follows it.
- **Simulated result** on two measured rooms (41 Hz–5 kHz): 3.45 → 2.1 dB (1.2 with the long block) and 6.0 → 4.1 dB (2.8 with the long
  block). Narrow bumps in the bass remain. About 2 dB more volume are lost.
- The expected result shown in the profile, the filter editor and the verification takes these limits into account. The one on the
  result and import screens remains that of the computation, with a warning. Without a usable classic equalizer, only the overall
  level of the bass is corrected. The app says so in both cases.

## 7. Microphone calibration

### 7.1 Accepted format

- UMIK-type `.cal` or `.txt` text file: an optional `"Sens Factor = … dB"` line, then pairs of frequency
  (Hz) / deviation (dB). Separators: space, tab, `;` or `,`; decimal comma recognized; comment lines
  (`*`, `#`, `;`, `//`, `"`) ignored.
- Rejected if a deviation exceeds ±30 dB in absolute value ("a measurement microphone deviates by a few
  dB at most") or if there are fewer than 10 points between 20 Hz and 20 kHz.
- The sensitivity ("Sens Factor") is kept for information but **is not used**: the measurement is
  relative (normalized), with no absolute level.

### 7.2 Processing

- Points outside 20 Hz–20 kHz are ignored; the rest are brought onto the 1/48-octave grid: average of
  the points falling within ±1/96 octave of a grid point if there are at least two, otherwise linear
  interpolation in log-frequency. Beyond the data, the last value is held (no extrapolation), with a
  warning.
- Convention: the value in the file is the microphone's deviation, **subtracted** from the measurement
  at each frequency; the curve is then renormalized over 500 Hz–2 kHz.
- The calibration is applied after the analysis of the point: the validity checks (section 3) apply to
  the uncalibrated response, but over the widened band (see 7.3) for the difference between sweeps.

### 7.3 What it corrects, and the condition for it to make sense

The calibration corrects the microphone's frequency response on the axis on which it was established,
and nothing else (neither directivity on another axis, nor absolute level). It widens the correction band
to 20 Hz–20 kHz, **within the range actually covered by the file**: the value held beyond the data says
nothing about the microphone. Allowed band = 20 Hz–20 kHz ∩ file range, never narrower than the band
without calibration (40 Hz–5 kHz): a 100 Hz–5 kHz file leaves 40 Hz–5 kHz, a 30 Hz–12 kHz file gives
30 Hz–12 kHz (`MicCalibrationBand`). This band bounds the reliable band of each point (section 3.2), and
therefore also the saved correction and target changes.

**In V1, the measurement is made with the microphone that Android routes by default, in practice the
phone's own: the app cannot deliberately use a USB microphone.** A calibration therefore makes sense only
if it describes **this microphone of this phone**, in the orientation used (microphone toward the
ceiling). The file of a USB measurement microphone (UMIK or other) applied to the phone's microphone
corrects nothing: it adds the inverse response of a different microphone and widens the correction band
to frequencies where the measurement is not reliable. The app cannot detect this error: it applies the
stored calibration to all subsequent measurements, whatever the microphone.

## 8. Verification

- Check measurement with the correction **active**, at the same positions, with the same validity
  checks. The sweep is played louder by the value of the negative input gain (ceiling −6 dBFS), so that
  the speaker receives the same level as at calibration time.
- The average is computed exactly as at calibration (normalization, weighted energy average, 1/6-octave
  smoothing, renormalization).
- Three distances to the target, all as RMS values after removal of the mean difference, over the useful
  band stored with the profile, on curves smoothed at 1/6 octave:

| Distance | Curve compared with the target |
| --- | --- |
| Before | original average (calibration) |
| Predicted | original average + the response that DynamicsProcessing actually produces, according to the model of 6.2 (bands and input gain), at the profile's intensity |
| After | average of the check measurement |

- Messages (hard-coded in French in the app): "not closer to the target" if after ≥ before; "but less
  than expected" if after exceeds the predicted value by more than 1 dB; otherwise "the correction
  works".
- The "before" distance of the verification is recomputed on the 1/6-octave curve; it may differ slightly
  from that of the computation (5.6), made on the curve smoothed for the computation.
- **Volume check (non-blocking)**: the correction stores a reference level, the median of the raw levels
  (3.6) of the points of the original measurement. During the verification, the active correction itself
  shifts the 500 Hz–2 kHz level (negative input gain, filter gains); the louder sweep changes nothing
  there (deconvolution by the played sweep). The app therefore compares median(raw levels of the
  verification) with reference + C, where C is the mean of the dB over 500 Hz–2 kHz of the response that
  DynamicsProcessing actually produces (model of 6.2, input gain included, at the profile's intensity).
  A deviation of more than 3 dB shows "Volume differs from the original measurement…", with no effect on
  the computed distances. A profile saved before this check (no reference): no check.

**What the verification proves**: that the correction is indeed applied to the sound (the effect is not
bypassed by the phone), that the effect model is consistent with what comes out, and that the response
**as seen by the same microphone, at the same positions** has moved closer to the target.

**What it does not prove**: that the real response has moved closer to the target. The microphone's error
(response, directivity) is the same in both measurements and cancels out in the comparison; a correction
that compensates a microphone defect passes the verification. It also says nothing about the other
listening positions, about phase, or about behavior at another volume.

## 9. Biases and limitations

### 9.1 Uncalibrated phone microphone

- **Frequency response**: not known. The project specification cites the Android CDD tolerance for
  unprocessed capture (±10 dB from 100 Hz to 7 kHz, much wider above). This is the reason for the
  40 Hz–5 kHz band without calibration. Within this band, the app **assumes** the microphone is flat:
  any slope or resonance of the microphone between 40 Hz and 5 kHz passes into the correction with the
  opposite sign.
- **VOICE_RECOGNITION source**: used when `UNPROCESSED` is not declared (the case of the test phone).
  Nothing in the code guarantees the absence of fixed manufacturer filtering on this source (a high-pass
  for example); only the AGC, NS and AEC effects exposed by the API are disabled.
- **Low-frequency roll-off**: a phone microphone may lose level in the bass. The app knows nothing about
  it. Possible effects: a low-frequency cutoff detected too high (the speaker's bass seems weaker than it
  is), and a bass deficit that the correction would want to compensate (limited by the "boost ≤ trend"
  rule, the ramp above the cutoff and the 6 dB ceiling).
- **Directivity**: at high frequencies, the microphone and the phone's body are directional and create
  reflections and diffractions specific to the object. The instruction (microphone toward the ceiling)
  makes the measurement reproducible, not exact. This is one of the reasons for the 5 kHz limit and for
  Q ≤ 2 above 500 Hz.
- **Individual units**: two phones of the same model may differ; a per-model calibration is not offered
  in V1.

### 9.2 Position and number of points

- The average of 5 to 9 points within a radius of the order of 50 cm around the head (specification)
  reduces the weight of local interference, but characterizes only that zone. The other positions in the
  room are not corrected for themselves.
- The energy average partially fills the narrow dips that move from one point to another and keeps the
  common peaks (modes): this is intended, the correction addresses what is common.
- Few points (3 at minimum in a room) give a poorly representative standard deviation: the 6 dB
  deactivation then becomes unreliable.
- The positions are not checked: the app does not know where the phone was placed.

**Observed repeatability** (2026-12-22; 52 recordings, a single Bose speaker, a single phone, a single room). Measured
again many times, the average curve of a session would stay within these limits about 95 times out of 100:

| Range | Average curve of a session |
| --- | --- |
| 50–300 Hz | about ±2 dB |
| 300 Hz–5 kHz | about ±1 dB |

- Estimated by random resampling of the points of a session, then by comparing whole sessions. Check on the three complete
  7-point sessions of the evening of 2026-12-22, displayed curves brought to the same mean level between 300 Hz and 5 kHz:
  standard deviation of a session of 0.6 dB in both ranges; two sessions differ by less than 1.8 dB at 95% of the
  frequencies, by 2.7 dB at most.
- The main source is where the phone is placed (about 1 dB in the bass, 0.5 dB above), far ahead of the repetitions of the
  sweep at one point (0.2 dB in the deepest bass, less than 0.05 dB elsewhere).
- **This is repeatability, not accuracy**: the error of the microphone (9.1) is the same in every measurement, so
  repeating does not reveal it, and it is not counted. These figures do not hold for another speaker, phone or room, and
  the app does not display them.

### 9.3 Room modes and dips that cannot be filled

A cancellation (destructive interference between the direct sound and a reflection, or a mode node)
cannot be filled with energy: adding level at that frequency also increases the signal that cancels. The
app takes this into account in three ways: no boost beyond the one-octave trend of the error, broad
(Q ≤ 1.5) and costly boosts, and deactivation where the standard deviation between points exceeds 6 dB.
Accepted consequence: the error after correction does not go down to zero. Peaks (excited modes), on the
other hand, are well reduced by a cut. The decay time of a mode is corrected only indirectly, by reducing
its amplitude at the measured point.

### 9.4 Magnitude only, no phase or time

- The computed filters are minimum-phase IIR biquads (identical Equalizer APO export). A minimum-phase
  correction of a resonance that is itself minimum phase also partly corrects its phase: this is an
  argument of the specification.
- **On the phone, this argument does not hold**: DynamicsProcessing applies real gains per FFT bin (zero
  phase per block), with a latency of about 170 to 186 ms. Only the magnitude is reproduced, up to the
  conversion error (6.4). The temporal behavior of a correction applied by FFT blocks (time aliasing,
  possible pre-echo on gains that vary quickly from one bin to the next) is not modeled by the app; the
  code assumes it is small for smoothly varying gains.
- No time alignment, no impulse response correction, no separate handling of speakers or channels.

### 9.5 Bluetooth and device processing

- **Processing specific to the speaker or head unit** (loudness, compression, volume-dependent bass
  boost): the measurement describes the chain at the volume used during the measurement. At another
  volume, the response may change and the correction may no longer suit (risk R5). The app does not
  detect this, except in part through the 1 kHz linearity test.
- **Volume varying between points**: each point is normalized, so a volume changed between two points
  (for example a rejected point redone louder) does not shift the average; but if the speaker processes
  the sound depending on the volume, the shape of that point differs and the average mixes two states of
  the speaker. The app warns beyond a 3 dB raw-level deviation (3.6), without rejecting the point; below
  3 dB, a volume change goes unnoticed.
- **Volume**: the app neither reads nor modifies the volume. With Bluetooth absolute volume, the phone's
  setting may be transmitted to the speaker and act on its internal processing; this interaction is not
  measured.
- **Nonlinear compression**: a sweep at −18 dBFS peak has a constant RMS value, very different from that
  of music. A speaker that compresses depending on level or frequency may behave differently with music
  than during measurement.
- **Codec**: the sweep and the music go through the Bluetooth encoding (SBC, AAC, etc.). The codec and
  its possible treble cutoff are part of the measured response; they are not identified.
- **Resampling**: the sweep is generated at 48 kHz; if the mixer runs at 44.1 kHz (A2DP on the test
  phone), Android resamples. Its effect near 20 kHz is not characterized by the app.
- **Rate**: the speaker's clock differs from the phone's and the playback rate may vary during a sweep
  (up to about 3,000 ppm according to the sprint 2 measurements cited in the code). Effect on the
  magnitude: a rate offset ε shifts the frequency scale by the same proportion (0.3 % for 3,000 ppm,
  about 1/230 octave), and spreads the impulse response by a few ms, which the 30 ms flat window before
  the peak absorbs (tolerance given by the code: ±5,000 ppm over 40 Hz–16 kHz).
- **Latency**: from 390 to 970 ms measured at sprint 1 according to the code; the search stops at 2 s.

### 9.6 Absolute level and safety

The app does not measure any level in dB SPL: everything is relative (dBFS at the microphone, normalized
curves). It therefore cannot guarantee the acoustic level targeted by the specification (75 to 80 dB
SPL), only a level sufficiently above the noise (SNR) and without microphone clipping.

### 9.7 Linearity of the microphone and of the chain

The 1 kHz test (−24 then −12 dBFS, expected difference 12 ± 0.5 dB) detects a gain control or a limiter
in the entire chain, at a single frequency and at two levels. It does not prove linearity at other
frequencies or at other levels. At sprint 1, the test phone's microphone proved linear from −15 to
−48 dBFS (risk R2). During each measurement, only the before/after background-noise check (± 1 dB,
500 Hz–8 kHz) watches for a moving gain.

### 9.8 Ambient noise

The SNR per frequency guarantees at least 20 dB over 100 Hz–5 kHz. Outside it (bass below 100 Hz, where
the background noise is often the strongest; treble with a calibration), the correction stops where a
point falls below 20 dB (sections 3.2 and 5.3): a noisy room therefore reduces the correction band
instead of distorting the correction. The 20 dB threshold bounds the bias to about 0.04 dB on the mean
power; the random error of a bin remains the one described in 3.1. Non-stationary noise is seen only
through the difference between sweeps. The microphone's own noise limits the SNR in very quiet rooms.

### 9.9 Earphones and headphones

The phone's microphone cannot measure a headphone (a coupler or an artificial ear is needed); the app
refuses to play the sweep if the output is headphones or earphones recognized as such (wired, USB, BLE
headset and hearing-aid types; Bluetooth headset or headphones class), or if the device has been set as
headphones or earbuds in the app. The "hands-free" class, also declared by many car radios, is let
through with a warning (D45; `safety/OutputGuard.kt`). A Bluetooth device
of the headset or headphones class that the user has set as a speaker or a car, after a confirmation, is also let
through with a warning (Bluetooth receiver plugged into a speaker, D73): the app cannot check this choice. Likewise, the app refuses to play the sweep on the
**phone's own loudspeaker** (D56): the microphone sits in the same body a few centimetres away and hears the
sound close to the phone rather than what reaches the ear; moving the phone between points moves both, and the
measured response mixes the loudspeaker's and the uncalibrated microphone's. The refusal also prevents
measuring the phone by mistake when a Bluetooth speaker has disconnected. A Bluetooth A2DP
output whose class cannot be read (permission denied) is let through with a warning. For these devices,
a measurement made elsewhere is imported (AutoEq, REW, FRD, CSV), normalized to 0 dB at 1 kHz, and the
inverse EQ aims at a Harman or diffuse-field target (at most 8 peaking filters, boost ≤ 6 dB, cut ≥
−15 dB, Q from 0.18 to 6, weight reduced to 0.3 above 10 kHz). If the file covers only part of the
spectrum, the EQ stays flat outside its range (zero deviation aimed at with full weight, no peaking filter,
rms deviations computed within the range only; `dataLowHz`/`dataHighHz` in `dsp/EqDesigner.kt`, range read
by `dsp/TextFileImporter.kt`). Reliability then depends entirely on the
imported measurement and on the difference between the measured unit and the user's.

### 9.10 Gap between DynamicsProcessing and the computed filters

- Conversion error of the 32 bands (6.4), especially in the bass.
- The effect model assumes the AOSP implementation; a manufacturer may have replaced it. Only the
  verification measurement reveals this.
- Some applications or phones may bypass or refuse the global effect; the app may also lose control of
  the effect to another effects application (logged).
- The Equalizer APO export reproduces the biquads, not the bands: on a PC, the correction is that of the
  computation (minimum phase, no latency), not that of the phone.

### 9.11 Other limitations noted in the code and the documentation

- **A single correction for both channels**: the measurement is mono (the same signal on both channels of
  a stereo speaker, captured together), and the same EQ is applied to left and right.
- **Fixed 500 ms window**: in a very reverberant room, part of the tail stays outside the window; in the
  bass, the 2 Hz resolution does not separate very close modes.
- **In-car measurement with the engine idling** (if the head unit switches off with the engine off): the
  specification accepts a less reliable measurement below 60 Hz; the app does not flag this in the
  result.
- **Profiles recomputed to another target** without a new measurement (D35): exact for profiles saved
  since sprint 7 (the computation's input curve is kept), approximate for older ones.
- **Device switching**: a slight click is possible when switching Bluetooth devices (known limitation in
  the user guide, `notice.md`, in French).

## 10. Real example

Measurements of 20/12/2026 (20 December 2026), a single point, Ulefone Armor X31 Pro phone (Android 14),
Bose Solo speaker over Bluetooth A2DP. The phone does not declare the `UNPROCESSED` source: capture in
`VOICE_RECOGNITION`. A **synthetic test calibration** was loaded: the checks were therefore made over the
widened 20 Hz–20 kHz band, and the correction band was 20 Hz–20 kHz before detection of the cutoff.

### 10.1 Pass 1: rejected

| Field | Value | Reading |
| --- | --- | --- |
| problèmes (problems) | `CLIPPING`, `SWEEPS_MISMATCH` | two reasons for rejection |
| pic (peak) | −0.42 dBFS | above the −3 dBFS limit: probable saturation of the microphone or the converter |
| sweep | −13.71 dBFS | captured RMS level, 40 Hz–16 kHz |

The captured level was 12.3 dB louder than in pass 2. The app does not change the volume: the difference
comes from a volume setting changed between the two passes. The difference between sweeps is probably a
consequence of the saturation (a clipping chain is no longer linear), though this cannot be proven with
these figures alone.

### 10.2 Pass 2: accepted

| Log field | Value | Meaning |
| --- | --- | --- |
| plan | 2 × 6.0 s | two 6 s sweeps |
| sweep | −26.02 dBFS | captured RMS level of the sweep, 40 Hz–16 kHz |
| bruit (noise) | −57.65 dBFS | background noise before the sweeps, same band |
| rsbLargeBande (wideband SNR) | 31.6 dB | (sweep − noise) in power, relative to the noise; diagnostic only |
| pic (peak) | −12.45 dBFS | 9.45 dB of margin under the −3 dBFS limit |
| latence (latency) | 468.5 ms | from the start of playback to the peak of sweep 1 (upper bound of the real latency) |
| cadence (rate) | 3,159 ppm, uncompensated | difference between the peaks of the two sweeps relative to the nominal spacing of 7.5 s |
| rsbMin (min SNR) | 28.1 dB at 2,248 Hz | minimum of the SNR per frequency (1/6 oct) over 100 Hz–5 kHz; threshold 20 dB |
| bandeFiable (reliable band) | 42–18,780 Hz | band around 1 kHz where the SNR reaches 20 dB, dips of the sound crossed (`creux=`, D54) |
| écartSweeps (sweep difference) | 0.24 dB at 2,153 Hz | largest difference in the core, at the computation's resolution (1/3 oct at this frequency) |
| horloges du téléphone (phone clocks) | playback −53 ppm, capture −1 ppm | rates measured on the phone side |

SNR per frequency (1/6 octave):

| Frequency (Hz) | 40 | 63 | 100 | 200 | 500 | 1,000 | 2,000 | 5,000 | 10,000 | 16,000 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| SNR (dB) | 18 | 30 | 33 | 47 | 46 | 41 | 38 | 39 | 37 | 44 |

Response of the point, smoothed at 1/6 octave, normalized over 500 Hz–2 kHz:

| Frequency (Hz) | 40 | 63 | 100 | 160 | 250 | 500 | 1,000 | 2,000 | 4,000 | 8,000 | 16,000 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| Level (dB) | −31.9 | −8.2 | −1.9 | 4.8 | 8.8 | 7.8 | 0.9 | −2.9 | −3.3 | −3.1 | 8.2 |

Low-frequency cutoff detected around 50 Hz (crossing of −10 dB between 40 and 63 Hz). The log of this
pass, predating the rule of section 5.3, gave a correction band of 50 Hz to 20 kHz. With the current
rule, the nominal 20 Hz–20 kHz band is first reduced to the reliable band 42 Hz–18.8 kHz, then raised to
the cutoff: correction band of 50 Hz to 18.8 kHz.

### 10.3 What can be concluded

- **Capture quality**: the minimum SNR of 28 dB in the core exceeds the 20 dB threshold. According to the
  order of magnitude from the code (section 3.1), the error due to noise there remains well below 0.4 dB
  after smoothing. The two sweeps agree to 0.24 dB: the measurement is **repeatable** at this point.
- **Bass**: at 40 Hz, the response is at −31.9 dB and the SNR at 18 dB; this point is below the cutoff,
  where the correction never amplifies. The −31.9 dB figure itself is imprecise (low SNR), but it serves
  only to locate the cutoff.
- **Rate**: 3,159 ppm between the two sweeps, i.e. about 23.7 ms more than expected over 7.5 s, while the
  phone's clocks differ by only −53 and −1 ppm. The offset therefore comes from downstream of the phone
  (Bluetooth link or speaker), as at sprint 2. On the magnitude, such an offset shifts the frequency
  scale by about 0.3 % and remains absorbed by the window (tolerance ±5,000 ppm according to the code);
  the 0.24 dB agreement between sweeps points the same way.
- **Latency**: 468.5 ms, within the 390 to 970 ms range observed at sprint 1, far above the 100 to 300 ms
  assumed by the initial specification.
- **Measurement taken before calibration**: the curve above is the one logged by the analysis, before the
  calibration is applied (the calibration is subtracted afterwards, in the result passed on). It
  therefore shows the response as seen by the phone's microphone.

### 10.4 What cannot be concluded

- **The shape of the curve is not the speaker's response**: it includes the uncalibrated phone
  microphone, the `VOICE_RECOGNITION` source, the room and the position. The +8.8 dB peak around 250 Hz
  may come from the room (mode, proximity of a wall) as much as from the speaker; a single point does not
  allow deciding. The +8.2 dB rise at 16 kHz is outside the reliable band of an uncalibrated phone
  microphone: it must not be interpreted.
- **The band above 5 kHz is an artifact of the test**: it was opened only because a (synthetic)
  calibration was loaded. In real use with this microphone and no calibration describing it, the band
  would be 50 Hz–5 kHz. With a calibration that does not match the microphone, the EQ would have tried
  to cut the rise at 16 kHz, which is perhaps a microphone defect: this is the risk described in 7.3.
- **One point is not a room measurement**: at least 3 valid points are needed (7 proposed).

### 10.5 Speaker compression and sweep level

In the sprint 1 linearity test, the Bose Solo speaker compressed by about 0.6 dB at −12 dBFS digital
(captured difference of about 11.4 dB instead of 12 dB). This result falls outside the ±0.5 dB tolerance
("limiter detected") but remains above 11 dB ("slight limiter, non-blocking"), hence a sweep at
−18 dBFS, 6 dB below the level at which compression was seen. Compression at −18 dBFS was not measured:
it is assumed to be lower, without proof.

## 11. Further work

Avenues identified in the project documentation, with no commitment to a date:

- **Calibrated USB measurement microphone**: explicit selection of the input device, check of its
  identity, and calibration tied to that microphone. This is the condition for the 20 Hz–20 kHz band to
  be reliable (the specification targets ±1 dB over 20 Hz–20 kHz in this case). V1.1 "Studio" (D37, in
  French) provides for measuring an external source in stereo.
- **Calibration of the phone's microphone by reference**: measure the same speaker with a calibrated
  microphone and with the phone, and deduce the correction of the phone's microphone (per-model
  calibration, story US-17; accuracy expected by the specification: about ±1 dB below 5 kHz, ±3 dB
  above).

## 12. Sources in the code

Paths relative to the repository root. `dsp/…` = `dsp/src/main/kotlin/io/github/mpastilles/justeson/dsp/`,
`app/…` = `app/src/main/java/io/github/mpastilles/justeson/`.

| Section | Main files |
| --- | --- |
| 2.1 Signal | `dsp/ExpSweep.kt`, `dsp/SweepPlan.kt`, `app/measure/MeasureContract.kt` (`PointConfig`), `app/flow/MeasureSession.kt` (level in verification) |
| 2.2 Playback and capture | `app/measure/MeasureAudio.kt`, `app/measure/SweepPointMeasurer.kt`, `app/correction/CorrectionHub.kt` (bypass during measurement) |
| 2.3 Deconvolution | `dsp/Deconvolution.kt`, `dsp/SweepInverse.kt`, `dsp/Fft.kt`, `docs/decisions.md` (D11) |
| 2.4 Peak and window | `dsp/PointAnalyzer.kt` (`PointAnalysisConfig`, `prominenceDb`), `dsp/Deconvolution.kt` (`extractAt`, `window`) |
| 2.5 Latency and rate | `dsp/PointAnalyzer.kt`, `dsp/ClockDrift.kt`, `app/measure/ClockRate.kt`, `app/measure/SweepPointMeasurer.kt` (`ClockProbe`) |
| 2.6 Response | `dsp/FrequencyResponse.kt` (`LogGrid`, `fromImpulse`, `normalized`), `dsp/SpatialAverage.kt` |
| 3 Checks | `dsp/PointAnalyzer.kt` (`reliableBand`), `app/measure/SweepPointMeasurer.kt` (`toResult`), `dsp/NoiseSpectrum.kt`, `dsp/MeasurementChecks.kt`, `dsp/LevelConsistency.kt` (volume between points), `app/flow/MeasureSession.kt` (`levelDeviationDb`), `app/measure/DefaultRoomAnalyzer.kt` (`levelCheck`), `docs/decisions.md` (D23) |
| 3.5 Linearity | `dsp/ToneLinearity.kt`, `app/audio/MicLinearity.kt`, `app/audio/MicLinearityTester.kt`, `app/flow/MeasurePlan.kt` (`LevelGuide`), `app/LevelCheckActivity.kt` |
| 4 Points | `app/flow/MeasurePlan.kt`, `dsp/SpatialAverage.kt`, `dsp/RoomAnalysis.kt`, `app/ResultActivity.kt`, `docs/decisions.md` (D24) |
| 5 Correction | `dsp/EqDesigner.kt`, `dsp/Smoothing.kt`, `dsp/TargetCurves.kt`, `dsp/RoomAnalysis.kt`, `dsp/Biquad.kt`, `dsp/ReliableBand.kt`, `app/measure/DefaultRoomAnalyzer.kt`, `app/correction/CorrectionRetarget.kt`, `docs/decisions.md` (D12, D13, D30) |
| 6 Android | `dsp/DynamicsProcessingMapper.kt`, `dsp/AndroidEq.kt`, `app/eq/EqEngine.kt`, `app/eq/EqService.kt`, `app/correction/CorrectionHub.kt`, `app/devices/OutputWatcher.kt`, `docs/decisions.md` (D26) |
| 7 Calibration | `dsp/TextFileImporter.kt`, `dsp/ImportContract.kt`, `app/measure/MicCalibrationStore.kt`, `app/measure/SweepPointMeasurer.kt` |
| 8 Verification | `app/correction/DefaultVerificationAnalyzer.kt`, `app/correction/VolumeCheck.kt`, `app/flow/MeasureSession.kt`, `app/VerificationActivity.kt` |
| 9 Biases | `app/safety/OutputGuard.kt`, `dsp/HeadphoneEq.kt`, `app/correction/CorrectionRetarget.kt`, `docs/risques.md`, `docs/notice.md`, specification (repository root) |
| 10 Example | logs produced by `dsp/PointAnalyzer.kt` (`summary`, `snrSummary`) and `app/measure/SweepPointMeasurer.kt` (`logCurve`, `ClockProbe`), `docs/risques.md` (R5) |
