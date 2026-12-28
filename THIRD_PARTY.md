# Third-party notices

NanoClaw Talk itself is [MIT](LICENSE). Runtime and test dependencies keep their own licences:

| Component | Licence | Notes |
|---|---|---|
| **Inter** 4.1 (`app/src/main/res/font/inter_*.ttf`) | SIL Open Font License 1.1 | Full text: [`docs/licenses/Inter-OFL.txt`](docs/licenses/Inter-OFL.txt) |
| **multiplatform-markdown-renderer** / `-m3` 0.46.0 | Apache-2.0 | [project](https://github.com/mikepenz/multiplatform-markdown-renderer); text: [`docs/licenses/Apache-2.0.txt`](docs/licenses/Apache-2.0.txt) |
| **UnifiedPush connector** 3.3.6 | Apache-2.0 | [project](https://github.com/UnifiedPush/android-connector); text: [`docs/licenses/Apache-2.0.txt`](docs/licenses/Apache-2.0.txt) |
| **Roborazzi** 1.84.0 (test only) | Apache-2.0 | [project](https://github.com/takahirom/roborazzi); text: [`docs/licenses/Apache-2.0.txt`](docs/licenses/Apache-2.0.txt) |
| **AndroidX, Dagger/Hilt, Ktor, kotlinx** (Compose, Room, WorkManager, DataStore, Lifecycle, serialization, coroutines, etc.) | Apache-2.0 | transitive Maven dependencies; own licence files ship in their POMs |

Pins live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
