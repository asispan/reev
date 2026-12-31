<p align="center">
  <img src="docs/hero.jpg" alt="Reev - Speak. Reev types." width="100%">
</p>

<p align="center">
  <b>The open-source (AGPL-3.0) Android keyboard you can talk to.</b><br>
  English &amp; emoji typing, plus push-to-talk dictation that runs on your phone or in the cloud.
</p>

<p align="center">
  <img alt="Android 8+" src="https://img.shields.io/badge/Android-8.0%2B-121826?style=flat-square&logo=android&logoColor=white">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.2-E2336B?style=flat-square&logo=kotlin&logoColor=white">
  <img alt="On-device" src="https://img.shields.io/badge/on--device-NVIDIA%20Parakeet-76B900?style=flat-square&logo=nvidia&logoColor=white">
  <img alt="Offline" src="https://img.shields.io/badge/works-offline-0E8C8C?style=flat-square&labelColor=121826">
  <img alt="No overlays" src="https://img.shields.io/badge/floating%20bubbles-none-0E8C8C?style=flat-square&labelColor=121826">
  <img alt="License: AGPL-3.0" src="https://img.shields.io/badge/license-AGPL--3.0-E2336B?style=flat-square&labelColor=121826">
</p>

<br>

## Talk in three moves

<table>
<tr>
<td width="33%" valign="top">

### 1 · Tap the mic
The mic sits in the top bar of the keyboard. One tap and the keys give way to a single, big talk button.

</td>
<td width="33%" valign="top">

### 2 · Hold &amp; speak
Your words stream live into the top strip as you talk. Want to go hands-free? A short tap locks it on, and it stops by itself after 1 to 5 seconds of quiet. Reev sets the wait automatically from how much you have spoken in that dictation.

</td>
<td width="33%" valign="top">

### 3 · Let go
Release, and polished text lands where your cursor is: punctuated, capitalised, with the *ums* and *uhs* gone.

</td>
</tr>
</table>

<p align="center"><img src="docs/screens.jpg" alt="Reev in light, dark, voice and emoji modes" width="100%"></p>

## What makes Reev different

<table>
<tr>
<td width="50%" valign="top">

**🔒 Private by default**<br>
Parakeet Ultra runs entirely on the phone: no network, no account, nothing leaves the device. The mic is off in password and incognito fields, and any API keys you add are encrypted with an Android Keystore key.

</td>
<td width="50%" valign="top">

**⚡ Built for speed**<br>
The model stays warm in memory, and the mic starts the moment your finger lands. Text arrives about half a second after you let go.

</td>
</tr>
<tr>
<td valign="top">

**🎛️ Your engine, your call**<br>
On-device NVIDIA Parakeet, or ElevenLabs, Cartesia, Smallest AI and Sarvam over realtime streaming. Switch from the chip in the voice panel.

</td>
<td valign="top">

**⌨️ A real keyboard, too**<br>
Glide typing, next-word predictions, context-aware suggestions (we'll vs well), optional Hinglish, long-press accents and digits, cursor swipe on the space bar, and 1,923 emoji. An optional clipboard (off by default) keeps copied text and images on the phone for an hour, or until you delete them if pinned.

</td>
</tr>
<tr>
<td valign="top">

**🌗 Light, dark, or both**<br>
It follows your system theme, or you can pin it to light or dark. The change applies instantly.

</td>
<td valign="top">

**🫧 Keyboard only, always**<br>
No floating bubbles, overlays or toasts. Reev never draws outside its own keyboard.

</td>
</tr>
</table>

<p align="center"><img src="docs/speed.jpg" alt="Release-to-text latency per engine" width="100%"></p>

## Engines

| | Engine | Runs | Model |
|---|---|---|---|
| 🟣 | **Parakeet Ultra** *(default)* | on-device · offline | Moondream's upgrade of NVIDIA `parakeet-tdt-0.6b-v3`, int8 via sherpa-onnx |
| 🟣 | NVIDIA Parakeet TDT 0.6B v2 | on-device · offline | `parakeet-tdt-0.6b-v2`, int8 via sherpa-onnx |
| 🟣 | TinyASR language packs | on-device · offline | Hindi + English, Marathi, Urdu, Bengali, Odia, Tamil, Telugu, Kannada, Russian, Spanish, French, German and more; 33-41 MB per pack |
| ⚫ | ElevenLabs | realtime WebSocket | `scribe_v2_realtime` |
| ⚫ | Cartesia | realtime WebSocket | `ink-2` |
| ⚫ | Smallest AI | realtime WebSocket | `pulse` |
| ⚫ | Sarvam | realtime WebSocket (beta) | `saaras:v3-realtime` |

<details>
<summary><b>Full benchmark numbers</b></summary>

<br>

Measured on one Snapdragon 8 Elite Gen 5 phone running Android 16. Each engine got the same 8.6 s utterance, streamed at real-time pace through the same code path the mic uses (`BenchReceiver`). These are single runs on one device, so treat them as indicative rather than a distribution; cloud numbers also depend on the network.

| Engine | First partial | Release → final | Transcript |
|---|---|---|---|
| Parakeet Ultra (warm) | 0.81 s | **0.49 s** | exact |
| Parakeet Ultra (cold, model load 2.7 s) | 3.5 s | 0.97 s | exact |
| Parakeet TDT v2 (warm) | 0.82 s | 0.50 s | exact |
| Cartesia ink-2 | 1.71 s | **0.11 s** | exact |
| Smallest pulse | 1.08 s | 0.19 s | missed one sentence break |
| ElevenLabs scribe_v2_realtime | 2.29 s | 0.47 s | exact |
| Sarvam | - | - | not benchmarked yet |

Real-mic check (audio played from a speaker into the phone's mic): Parakeet Ultra transcribed 10.9 s of speech in 650 ms, word for word.

</details>

## Get started

1. **Build & install** the APK (see *Build from source* below).
2. **Open Reev** and complete the three setup steps: enable it, switch to it, and allow the microphone.
3. **Choose a voice engine.** Download Parakeet Ultra in the app (~630 MB, one time, resumable), or paste an API key for ElevenLabs, Cartesia, Smallest or Sarvam.
4. In any text field, tap the mic and talk.

<details>
<summary><b>Build from source</b></summary>

<br>

```bash
# JDK 21 · Android SDK 36 · AGP 9.5 · Gradle 9.9
./tools/fetch_deps.sh        # one-time: sherpa-onnx AAR → app/libs (pinned + SHA-256 checked)
./tools/build_tinyasr.sh     # one-time: TinyASR for both ABIs (needs rustup + the Android NDK)
./tools/build_swipe.sh       # one-time: swipe model runtime for both ABIs (Android NDK)
./gradlew assembleDebug      # or: ./tools/deploy.sh to build + install over USB

# release builds need your own upload key; they refuse to fall back to the debug key
REEV_KEYSTORE=/path/to/upload.jks REEV_KEYSTORE_PASSWORD=... ./gradlew bundleRelease

# optional (debug builds): push API keys from env vars instead of typing them
REEV_CARTESIA_KEY=... python3 tools/inject_keys.py
```

Benchmark any engine on a connected phone:

```bash
adb push test.wav /sdcard/Android/data/com.asis.reev/files/test.wav
adb shell am broadcast -n com.asis.reev/.BenchReceiver --es engine local \
    --es wav /sdcard/Android/data/com.asis.reev/files/test.wav
adb logcat -s ReevBench
```

Download models from inside the app. If you `adb push` them into `Android/data/com.asis.reev`, they end up owned by the shell user and the app can't read them.

</details>

## FAQ

<details>
<summary><b>Is "Parakeet Ultra" an NVIDIA model?</b></summary>
<br>
It's built on one. Parakeet Ultra is Moondream's further-trained version of NVIDIA's <code>parakeet-tdt-0.6b-v3</code>: same 0.6B architecture, lower error rate. If you want NVIDIA's own weights, Reev also ships NVIDIA's English-only Parakeet TDT v2.
</details>

<details>
<summary><b>Does my voice leave the phone?</b></summary>
<br>
Not with the on-device engines (Parakeet, TinyASR); they're fully offline. With a cloud engine, audio streams directly from your phone to the provider you picked. There's no Reev server in between.
</details>

<details>
<summary><b>Where are my API keys stored?</b></summary>
<br>
In the app's private storage on your phone, encrypted with an AES-256-GCM key that never leaves the Android Keystore. They're excluded from backups, hidden from screenshots of the settings screen, and only sent to the matching provider. Clear the field to delete a key. Encryption at rest doesn't protect against a rooted or compromised phone, so use a scoped, spend-limited key where your provider offers one.
</details>

<details>
<summary><b>Does it work with TalkBack?</b></summary>
<br>
From 0.1.2, yes. Slide a finger over the keyboard to hear each key and lift to type it (TalkBack's default typing method), or double-tap if you've chosen that in TalkBack. The mic is the last item in the bar above the keys, named "Voice typing". Because holding a button doesn't work under a screen reader, "Start dictation" is a toggle there: activate it once to start, and "Stop and insert" to finish. Reev stays silent while the mic is open so the screen reader's voice isn't transcribed.
</details>

<details>
<summary><b>Which phones does it support?</b></summary>
<br>
Android 8.0+ phones on arm64 or armv7. On-device dictation works best on recent flagship chips; older phones may prefer a cloud engine.
</details>

## Honest limitations

- Parakeet isn't a streaming model. Live text comes from re-decoding the growing buffer every 0.7 s, which costs battery on long dictations. Reev doesn't use the phone's NPU yet.
- Typing is English only (with optional Hinglish suggestions). Dictation in other languages needs a TinyASR pack or a cloud engine.
- TinyASR's Hindi + English pack writes Hindi in Devanagari, not in Roman letters, and got roughly one word in five wrong on two Hinglish test sets (18-22% word error rate, counting spelling differences). It was measured on a Mac, not yet on a phone. The other packs haven't been tested by Reev.
- Cloud engines use your own long-lived provider key on the device. There's no token broker, by design (no Reev server).
- The benchmark is from a single phone; there's no automated on-device performance suite yet.
- Emoji come without skin-tone variants for now.
- Screen-reader support is new in 0.1.2. Every key, the mic and the emoji panel are named and can be activated, and it passes an on-device check that drives the keyboard through the accessibility API (`A11yProbe`). It has not yet been through a hands-on TalkBack session by a blind user. With a screen reader on, glide typing and the space-bar cursor drag aren't available, and long-press alternatives are offered as actions on the key.

## Credits

Ideas for dictation polish (keeping the model warm, removing fillers, detecting a silent mic, windowing long audio) came from studying [Spokenly](https://spokenly.app). The flow was inspired by [Wispr Flow](https://wisprflow.ai).

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0): on-device inference
- Glide typing decoder: adapted from [FlorisBoard](https://github.com/florisboard/florisboard)'s statistical classifier and [AnySoftKeyboard](https://github.com/AnySoftKeyboard/AnySoftKeyboard/pull/1870) (Apache-2.0), using the SHARK2 shape + location method
- [Parakeet Ultra](https://huggingface.co/moondream/parakeet-ultra) by Moondream (CC-BY-4.0); int8 ONNX export by `mldecode`
- [NVIDIA Parakeet TDT 0.6B v2](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v2) (CC-BY-4.0)
- [TinyASR](https://github.com/dkaraush/tinyasr) library (GPL-3.0-or-later) and [language packs](https://huggingface.co/TelegramMessenger/TinyASR) (GPL-3.0)
- Word frequencies: [hermitdave/FrequencyWords](https://github.com/hermitdave/FrequencyWords) (CC-BY-SA-4.0)
- Swipe model: trained by Reev on the [swipe.futo.org dataset](https://huggingface.co/datasets/futo-org/swipe.futo.org) (MIT); extra swipe vocabulary from [wordfreq](https://github.com/rspeer/wordfreq) (CC-BY-SA-4.0)
- Everyday English sentences: [Tatoeba](https://tatoeba.org) (CC-BY 2.0 FR), for contractions and word-pair context
- Hinglish vocabulary and word pairs: [Hinglish Everyday Conversations 1M](https://huggingface.co/datasets/Abhishekcr448/Hinglish-Everyday-Conversations-1M) by Abhishek Khatri (MIT; synthetic GPT-4o-mini conversations)
- Emoji data: Unicode `emoji-test.txt` v18

Models are downloaded at runtime from a pinned commit, with every file checked against its SHA-256. They aren't bundled. Full notices and licence texts: [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## License

Reev's source code is licensed under the [GNU Affero General Public License v3.0 only](LICENSE) (`AGPL-3.0-only`). You can read, run, modify and share it. If you distribute Reev or a modified version, or offer a modified version to users over a network, you must release your complete source under the same licence. The lexicon data in `app/src/main/assets/lexicon/` is licensed under CC BY-SA 4.0. Third-party components keep their own licences; see [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

<p align="center"><sub>Made in Bangalore · speak freely</sub></p>
