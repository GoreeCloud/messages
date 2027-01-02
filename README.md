# GoreeCloud Messages

Every number. Every conversation.

A native, open-source Android messaging app for SMS, MMS and RCS, planned as an alternative to Google Messages. It uses the phone carrier only and has no internet chat of its own.

**State: in development. There is no app to install yet.** What exists is the foundation below. There are no screens, no MMS and no RCS.

| Part | What it does |
| --- | --- |
| `src/` | The rules, in Rust and without other packages: the five places (Chats, Archive, Trash, Spam, Settings), one-time-code recognition, and the decision whether a message may be sent. |
| `android/native/` | Lets Android ask those rules. Only numbers cross over, so it needs no JNI package and has no `unsafe` block. |
| `android/carrier/` | Android library in Kotlin: sends and receives SMS as the default SMS app, on a chosen SIM. |

## How a message is sent

1. The app writes down that it is about to send, before Android gets the message.
2. The Rust rules check the SMS role, the permission, the SIM and the state. Any doubt means no.
3. Right before the radio, role, permission and SIM are checked once more.
4. Android's answer for every part is recorded. Only a message that certainly never left may be tried again, and only after a yes for exactly that message. If it is unclear whether it left, it stays "unknown" and is never sent again by itself.

The library's own record holds no text and no phone number, only a fingerprint. The messages themselves are in Android's shared message store, where every app with the SMS permission can read them. SMS is not encrypted.

## Build and test

Rust 1.99.1, 64-bit Linux:

```
cargo fmt --all --check
cargo clippy --locked --workspace --all-targets -- -D warnings
cargo test --locked --workspace
```

Android 8 (API 26) and later. Needs JDK 21, Android platform 36, NDK 28.2.13676358 and the Rust targets `aarch64-linux-android` and `x86_64-linux-android`:

```
cd android
./gradlew :carrier:testDebugUnitTest :carrier:lintDebug :carrier:assembleRelease
```

`android/tests/with_emulator.sh` sends and receives messages in a new emulator. It runs only on GitHub's machines, so that it can never touch a real phone.

## More

[Implemented](docs/IMPLEMENTED%20FEATURES.md) · [Planned](docs/PLANNED%20FEATURES.md) · [Roadmap](docs/ROADMAP.md) · [Changes](docs/CHANGELOGS.md) · [Integrations](docs/INTEGRATIONS.md) · [Security](SECURITY.md)

Licensed under [Apache-2.0](LICENSE). The published code has no third-party code except the Kotlin standard library (Apache-2.0). Tests use JUnit 4 (EPL-1.0) and AndroidX Test (Apache-2.0). The Gradle wrapper (Apache-2.0) is included for building.
