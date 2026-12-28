# ak7604dsp (`topway-ak7604-dsp`)

> 🌐 **Language:** **English** | [Türkçe](README.tr.md)

**ak7604dsp** is a **rootless**, dark-themed Android DSP controller and real-time Dynamic Loudness / High-Volume Protection companion app for **Topway TS18** head units equipped with the **AKM AK7604** DSP chip.

It communicates directly with the head unit MCU via Java reflection against Topway's framework `android.tw.john.TWUtil` class — **no root, no Magisk, and no `android.uid.system` (`sharedUserId`) required**.

---

## Verified Hardware & Compatibility

| Component | Verified Value |
| :--- | :--- |
| **Platform** | Topway TS18 (Android head unit with `android.tw.john.TWUtil`) |
| **MCU Version** | `Ts18.1.1-100-10-A5489D-250605` |
| **DSP Chip** | **AK7604** (chip code `8` parsed from `what=266`) |
| **Volume Range** | `0..30` steps (live MCU master volume via `what=515`) |

> **Compatibility Notice:**
> * Other Topway DSP chips (`ROHM`, `AK7602`, `SI47925`, `PT2313`) are **not yet verified**.
> * Non-Topway head units with an AK7604 chip (e.g., **FYT / UIS7862**, MTK `ICarService`, etc.) will **not** work because they do not provide `android.tw.john.TWUtil`.

---

## Features

* **Customizable Dynamic Loudness (Foreground Service — up to `+20 dB` Bass & Treble):**
  * Automatically switches to Custom EQ (`cmd 0 = 1`) and listens continuously to live MCU volume (`what=515`).
  * Computes exact **AK7604 fixed-point 30-byte IIR biquad coefficients** (double-precision on bands `1..8`, single-precision on bands `9..16`, `fs = 48 kHz`, `Q = 1.4`) in real time.
  * **Unified Automatic Hardware Loudness Stacking (`0..+20 dB` Bass & Treble, No Headroom Shift):** Keeps vocals/mids untouched. Managed from `peakTarget = max(Bass, Treble)`: uses pure EQ (`±12 dB`) with Hardware Loudness OFF (`write(257, 37, 0)`) up to `+12 dB`, automatically stacks Hardware Loudness Low (`cmd 37 = 1`, `12.1..+16 dB`) and High (`cmd 37 = 2`, `16.1..+20 dB`) above `+12 dB` (subtracting the HW offset from both Bass and Treble EQ targets), and turns it OFF automatically when volume rises or High-Volume Protection engages (with state caching to avoid MCU spam).
  * **Low-Volume Slope (`Vol 1 → Vol Start`):** Optional two-stage knee with independent `Vol 1 Peak Bass` (`0.0..+20.0 dB`) and `Vol 1 Peak Treble` (`0.0..+20.0 dB`, `0.5 dB` step).
  * **Decay Mode:** Choose between **Auto (`Vol Start → Vol End`)** or **Custom Slope (`%1.0..%20.0` per step)**.
  * **Curve Shape (Gamma):** Adjustable `0.3..3.0` (`1.0` linear, `< 1.0` fast initial drop, `> 1.0` slow initial drop).
  * **Live `0..+20 dB` Curve Graph:** Real-time `Canvas` chart displaying both Bass and Treble curves on a `0..+20 dB` scale, `+12 dB` Hardware Loudness stacking threshold, knee point, High-Volume Protection zone, and live MCU volume dot.
* **High-Volume Protection (Harman Mode — Above `Vol End`):**
  * **Dynamic HPF (`40–125 Hz`):** Smoothly raises Front/Rear HPF from your baseline HPF up to the target (`40–125 Hz`) as volume climbs from `Vol End` to `30` (never lowers below your baseline HPF; immediately restores baseline when volume drops back).
  * **Sub-Bass Cut (`31–50 Hz`) & Mid-Bass Boost (`80–125 Hz`):** Protects door speakers from over-excursion while keeping punchy mid-bass at high volume (`treble` stays flat `0 dB`).
* **Dedicated Bass / Treble (Tone) Tab:**
  * Clean, car-friendly **Bass (`-12.0..+12.0 dB`)** and **Treble (`-12.0..+12.0 dB`)** SeekBars (`0.5 dB` step with `− / +` buttons) plus a one-tap **Reset (`0.0 dB`)** button.
  * Merged into the unified central EQ calculation alongside Dynamic Loudness and High-Volume Protection (clamped to MCU `±12 dB`, never attenuating mids), persisted in `SharedPreferences`, and automatically restored on `BOOT_COMPLETED` and wake-from-sleep.
* **Clean 5-Tab Automotive Layout (`Crossover` | `Subwoofer` | `Loudness` | `Bass / Treble` | `Time & DAC`):**
  * **Front & Rear Crossover Tab (`Kesim`):** Dedicated exclusively to **Front HPF (`cmd 42`)** and **Rear HPF (`cmd 43`)** with smooth `0..110` SeekBars, `− / +` fine tuning, debounced MCU writes, and real Hz + raw MCU readout.
* **Dedicated Subwoofer Management Tab (Default: OFF):**
  * **Safe Master Guard:** Disabled by default — no Subwoofer commands (`cmd 38, 39, 44, 49, 54`) are sent to the MCU (including on boot or wake-from-sleep) until explicitly enabled.
  * **AK7604 Hardware Controls:** **Sub Output / Mute (`cmd 49`, `0..9`)**, **Sub Base Gain (`cmd 38`, `0..120`)**, **Sub LPF (`cmd 39`, `25, 32, 40, 50, 63, 80, 100, 125, 160, 200, 250 Hz`)**, and **Sub Phase `0° / 180°` (`cmd 44`, Bit 5 = `32`)** while preserving door speaker phase bits (`0..3`). All settings persist in `SharedPreferences` and auto-restore on `BOOT_COMPLETED` and wake-from-sleep when enabled.
  * **Optional Dynamic Sub Boost (Default: OFF, `+0..+60` units):** Gradually boosts `SUB OUT` gain (`cmd 38`) at low volumes in parallel with the Dynamic Loudness curve, smoothly returning to base level as volume rises (with live active Sub gain shown in the foreground service notification).
* **Time Alignment & AK7604 DAC Digital Filter:**
  * Per-channel delay (`FL/FR/RL/RR/Sub`, `cmd 50..54`, `0..12` steps, `0.5 ms / 17 cm` per step) + one-tap reset.
  * AK7604 DAC roll-off filter selector (`cmd 55`: Sharp, Slow, Short Delay Sharp, Short Delay Slow).
* **Auto-Start & Sleep/Wake MCU Resynchronization:**
  * `BootReceiver` listens to `BOOT_COMPLETED`, `LOCKED_BOOT_COMPLETED`, and `QUICKBOOT_POWERON`.
  * `START_STICKY` silent (`IMPORTANCE_LOW`) Foreground Service listens to `ACTION_SCREEN_ON` and `ACTION_USER_PRESENT`, waits `1500 ms` for the MCU to wake, checks/reopens `TWUtil`, refreshes `write(257, 255)`, and re-applies all saved DSP settings and active volume curves.
* **Zero-Dependency In-App GitHub Auto-Updater:**
  * Silently checks GitHub `releases/latest` once per session on startup (pure `HttpURLConnection` + `org.json`, no external libraries) and includes a manual **Check for Updates** button in the System card.
  * Downloads `ak7604dsp.apk` into app cache with a live progress percentage bar and launches the system installer directly via a lightweight `ApkFileProvider` (`ContentProvider`, using `INTERNET` and `REQUEST_INSTALL_PACKAGES`).

---

## Installation

1. Download **`ak7604dsp.apk`** from the [GitHub Releases](https://github.com/stqlthd/topway-ak7604-dsp/releases) page and install it on your head unit (`adb install -r ak7604dsp.apk` or via USB file manager).
2. **Disable Battery Optimization** for `ak7604dsp` in Android Settings so the background service is not killed.
3. **Add `ak7604dsp` to Topway's Sleep Whitelist** (Head unit Settings → Car Settings / Sleep Whitelist) so the app survives ACC off / deep sleep and resyncs the MCU on wake.

---

## Screenshots

> Screenshots will be placed in [`docs/screenshots/`](docs/screenshots/).

---

## Building from Source (`build.ps1`)

No Gradle wrapper is required — the project compiles directly using the Android SDK (`aapt2`, `d8`, `zipalign`, `apksigner`) and JDK 8+ via PowerShell:

```powershell
# Default local debug build (auto-detects ANDROID_HOME / JAVA_HOME)
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

For release signing, pass your keystore via environment variables (never commit keystores or passwords):

```powershell
$env:AK7604DSP_KEYSTORE   = "C:\path\to\release.keystore"
$env:AK7604DSP_KEY_ALIAS  = "your-alias"
$env:AK7604DSP_STORE_PASS = "your-store-password"
$env:AK7604DSP_KEY_PASS   = "your-key-password"
powershell -NoProfile -ExecutionPolicy Bypass -File .\build.ps1
```

Output APK: `ak7604dsp.apk` (`minSdk 26`, `targetSdk 33`).

---

## Community Compatibility Reports

If you test `ak7604dsp` on another Topway unit, please open an Issue with:
* Full **MCU version string** (from `what=266`, e.g. `Ts18.1.1-100-10-A5489D-250605`)
* **DSP chip code** (4th hex char of the 4th segment in `what=266`, e.g. `8 = AK7604`)
* **Max volume** (`arg2` reported by `what=515`, e.g. `30`)
* **Android version** (e.g. Android 10 / 12 / 13)

---

## Disclaimer

This software sends hardware DSP/EQ/crossover commands directly to your head unit's MCU. **Use at your own risk.** Excessive bass boost or improper HPF/LPF settings at high volume can damage speakers, amplifiers, or hearing. Start with conservative gain values and test gradually.

## License

Licensed under the [PolyForm Noncommercial License 1.0.0](LICENSE). Personal and noncommercial use, modification, and development are permitted; commercial use, resale, and commercial distribution are prohibited.
