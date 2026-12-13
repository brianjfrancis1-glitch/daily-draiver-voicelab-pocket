# Daily DrAiver Voice Lab - Pocket Edition

Offline text-to-speech for Android (built for the Samsung Galaxy S23 FE).

- Voices: Kokoro v1.0 (Apache 2.0), British voices George, Daniel, Fable, Lewis, Emma, Isabella, Alice and Lily.
- Engine: sherpa-onnx 1.12.40 (Apache 2.0), downloaded at build time.
- Speak, Stop, Save (to Downloads > Voice Lab). Speed 70 to 130%.
- Batch: one recording per line of the text box (or a loaded .txt/.csv file). Files are numbered 001.wav, 002.wav... in Downloads > Voice Lab > Batch_<date>_<voice>, with index.csv. Stop keeps everything recorded so far. The screen stays awake during a batch.
- Other apps can ask it to speak: intent action `com.dailydraiver.voicelab.SPEAK`, extra `text`, optional extra `voice` (for example `Lewis`).
- Spoken spellings: "Daily DrAiver" is said "Daily Driver", "Office U" is said "Office You", "Clawd" is said "Clawed".
- Signing: personal sideload build signed with a fixed copy of Android's standard public debug key, so new builds install as updates. Not for store release.

## Building

Every push to `main` runs `.github/workflows/build.yml`. It downloads the engine and voices, builds the APK and publishes it as a GitHub release named `build-N`. If a build fails, its log is saved to the `ci-logs` branch (`ci-log.txt`).

## Likely blockers

| Where you could get stuck | Ready-made fix |
|---|---|
| Build fails | Read `ci-log.txt` on the `ci-logs` branch. Most likely causes: a changed sherpa-onnx download name or version (check the releases page and update `SHERPA_VERSION`), or a Kotlin/Gradle mismatch (AGP 8.5.2, Kotlin 1.9.24, Gradle 8.9, JDK 17 are tested together). |
| Phone says "App not installed" | The new build was signed differently from the one already on the phone. Uninstall the old Voice Lab Pocket once, then install the new one. Later builds update in place. |
| First launch takes a while | One-time unpacking of about 160 MB of voice files. It shows a message and only happens once per install. |
| "Couldn't start the voices" | Usually low storage space, because the voices need about 160 MB free. Free some space and reopen the app. |
| Saved files not visible | Look in Files › Downloads › Voice Lab. Some gallery or music apps don't show WAV files from Downloads. |
| Very long batches | Keep the app open, because the screen is kept awake automatically. Stop keeps finished lines, so restart a batch with only the remaining lines. |

**Blocked? Make Plan B the Plan A, and state what's needed.**

Brian decides. ME plans. Gem Gem checks. Office U writes. Clawd builds.
