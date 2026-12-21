<p align="center">
  <img src="fastlane/metadata/android/fr-FR/images/icon.png" alt="" width="128">
</p>

<h1 align="center">Juste son</h1>

<p align="center">Measure your speaker with your phone's microphone.<br>Correct the sound everywhere, with no tracker.</p>

<p align="center">
  <a href="LICENSE"><img alt="License GPL v3 or later" src="https://img.shields.io/badge/license-GPL%20v3%2B-0E9F93?style=flat-square"></a>
  <img alt="Android 9 or newer" src="https://img.shields.io/badge/Android-9%2B-0E9F93?style=flat-square">
  <a href="CHANGELOG.md"><img alt="Version 1.0.0" src="https://img.shields.io/badge/version-1.0.0-0E9F93?style=flat-square"></a>
  <img alt="No trackers" src="https://img.shields.io/badge/trackers-none-0E9F93?style=flat-square">
  <img alt="No Internet permission" src="https://img.shields.io/badge/Internet-no%20permission-0E9F93?style=flat-square">
  <img alt="No dependencies" src="https://img.shields.io/badge/dependencies-none-0E9F93?style=flat-square">
  <img alt="2 MB APK" src="https://img.shields.io/badge/APK-2%20MB-0E9F93?style=flat-square">
  <a href="README.fr.md"><img alt="English and French" src="https://img.shields.io/badge/languages-English%20%7C%20French-0E9F93?style=flat-square"></a>
</p>

Juste son is a free Android app that measures a Bluetooth speaker, a hi-fi system or your car stereo
**where you actually listen**, computes a corrective equalizer and applies it to **all the phone's sound**
(Spotify, YouTube, podcasts…). Each device keeps its own profile, reloaded automatically when it connects.
A verification measurement shows, with numbers, what the correction actually changed.

[Version française](README.fr.md) · [User guide (French)](docs/notice.md) ·
[Measurement method (technical document)](docs/measurement-method.md) · [License GPL-3.0-or-later](LICENSE)

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1_home.png" width="30%" alt="Home: current audio output, loaded profile, automatic correction">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2_setup.png" width="30%" alt="Measurement setup: room or car, target curve, number of points, placement tips">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3_room_points.png" width="30%" alt="Measurement: map of the spots around the listening position, point weight">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4_car_points.png" width="30%" alt="Car measurement: spots at the driver and passenger seats">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/5_devices.png" width="30%" alt="My devices: each device with its profile and correction curve">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/6_profile.png" width="30%" alt="Correction profile: intensity, before / after listening, target sound">
</p>
<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/7_curves.png" width="30%" alt="Measured, target, correction and expected result curves, corrected band, filters">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/8_import.png" width="30%" alt="Import: headphone or earbud measurement, Equalizer APO or AutoEq profile, microphone calibration">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/9_settings.png" width="30%" alt="Settings: language, microphone calibration, profile backup">
</p>

<p align="center"><sub>Screenshots of the French interface; the app is fully available in English.</sub></p>

## Why

A speaker never sounds like its spec sheet: the room adds 10 to 15 dB bumps in the bass, a car cabin even
more. Correction tools exist, but they are tied to one brand (Sonos, WiiM, Bose…), need a computer and a
measurement microphone (REW, Dirac Live, SoundID), or are set by ear (Android equalizers). Juste son does
everything on the phone, for any speaker.

## What the app does

- **Guided measurement**: 5 to 9 spots around the listening position, or driver and passenger in a car.
  Sine sweeps, with level, noise and consistency checks on every point.
- **Correction**: parametric equalizer (up to 2 shelves and 10 peaking filters) that brings the average of
  the points closer to a target curve, cutting bumps rather than filling dips. Adjustable intensity,
  before / after comparison, filter editing.
- **Everywhere, automatically**: the correction applies to all the phone's sound and switches by itself
  when you connect another device. A master switch turns everything off.
- **Verification**: a new measurement, with the correction on, compares the distance to the target
  before, expected and obtained.
- **Headphones and earbuds**: import of AutoEq measurements (Harman targets) or of a ParametricEQ profile.
- **Exports**: Equalizer APO for a computer, profile backup and restore.
- **38 languages** (French, English, every official EU language and the most spoken languages in the world), light and dark theme.

## A correction you can check

Real example, Bose Solo speaker in a living space, Ulefone Armor X31 Pro phone, 7 points:

| Distance to the target, 50 Hz–5 kHz | |
| --- | --- |
| Before correction | 4.9 dB |
| Expected (app's computation) | 2.7 dB |
| **Measured with the correction** | **2.6 dB** |

The room resonances between 120 and 200 Hz (up to +15 dB) drop to about +5 dB.

## What it does not claim to do

The app would rather correct less than correct wrongly:

- **Band limited to what is reliable.** A phone microphone is only accurate between about 40 Hz and 5 kHz:
  without calibration, the correction stops there. It also stops where the measurement is buried in noise
  (signal-to-noise ratio below 20 dB on any single point), and below the speaker's low-frequency cutoff,
  which is never pushed.
- **Warnings** when the volume changed between two points or since the original measurement.
- **Magnitude only**: neither phase, nor time, nor the room's cancellation dips, which no equalizer can
  fill.
- All known biases are described in the [measurement method](docs/measurement-method.md), with the sources
  in the code.

## Documentation

| Document | Content |
| --- | --- |
| [Measurement method](docs/measurement-method.md) ([français](docs/methode-de-mesure.md)) | For sound engineers and acousticians: measurement chain (sweep, deconvolution, latency, clock drift), validity checks, correction design, application in Android, calibration, verification, biases and limitations, real worked example, sources in the code. |
| [User guide](docs/notice.md) (French) | Complete instructions, troubleshooting. |
| [V1 specification](Spécification%20application%20de%20correction%20EQ%20par%20mesure%20acoustique.md) (French) | Original requirements. |
| [Decision log](docs/decisions.md) (French) | Project choices and their reasons (takes precedence over the specification). |
| [Tester guide](docs/testeurs.md) (French) | What is expected from testers and how to report a problem. |
| [Changelog](CHANGELOG.md) | What's new in each version. |

## Privacy

No ads, no trackers, no telemetry, **no Internet permission**: nothing leaves the phone. The microphone is
only used during measurements, and the published version keeps no recordings: only curves and profiles,
in the app's private storage.

Permissions: microphone (measurement), Bluetooth (recognize the connected device), notification and
foreground service (keep the correction running), boot (restart it), audio settings.

## Installation

- **APK**: `.apk` file of the latest version in the repository's *Releases*, to open on the phone (allow
  installs from that source). About 500 KB.
- **F-Droid**: coming.

SHA-256 fingerprint of the signing certificate, to check that the APK comes from the author:

```
48:E0:8A:BC:69:13:72:CB:53:BA:6A:E6:29:84:2F:0A:A8:33:72:69:8E:2D:24:4E:33:A6:E6:03:B7:2A:9A:91
```

## Quick start

1. Connect the speaker, open the app, tap **New measurement**.
2. Put the phone on a stable stand at the listening position, follow the suggested spots, stay quiet and
   keep the same volume.
3. Look at the result, then **Apply this correction**.
4. Adjust the intensity, compare before / after, run a **verification measurement**.

## Compatibility and known limitations

- Android 9 (API 28) or newer.
- The correction uses Android's global effect (`DynamicsProcessing`, session 0): some apps or phones may
  bypass or refuse it.
- This effect adds about 170 ms of latency, on top of Bluetooth's: irrelevant for music, sometimes visible
  as lip-sync offset in videos.
- A slight click may occur when switching Bluetooth devices.
- Headphones and earbuds cannot be measured with the phone's microphone: import a measurement made on a
  coupler instead.

## Build

JDK 17 or newer, Android SDK (compileSdk 37). No external dependencies.

```sh
./gradlew :dsp:test :app:testDebugUnitTest      # tests
./gradlew :app:assembleDebug                    # development build (keeps recordings, test screens)
./gradlew :app:assembleRelease                  # published build, unsigned: then signed by the author (docs/signature.md, French)
```

The published build is reproducible: two builds produce the same APK.

| Folder | Role |
| --- | --- |
| `dsp/` | Computation core in pure Kotlin, no Android: sweep, deconvolution, smoothing, spatial averaging, filters, EQ design, import |
| `app/` | Android app (native views, no libraries) |
| `docs/` | User guide, measurement method, decisions, sprints, signing, tester guide (mostly in French) |
| `fastlane/` | Description and screenshots for F-Droid |

## License

GPL v3 or later (see [`LICENSE`](LICENSE)). Target curves come from
[AutoEq](https://github.com/jaakkopasanen/AutoEq), © Jaakko Pasanen, MIT license (see `docs/licences/`).
