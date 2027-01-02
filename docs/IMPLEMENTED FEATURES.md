# Implemented features

There is no app yet. These parts exist and are tested.

## Rules (Rust)

- SMS, MMS and RCS as the only transports, and the five separate places Chats, Archive, Trash, Spam and Settings.
- Archive, spam, trash and restore as strict steps. Restoring spam never moves it to Chats.
- Recognition of one English one-time code in a message. Unclear messages are left alone.
- The decision whether a message may be sent, with a yes that fits only one exact message.

## SMS on Android (Kotlin library, Android 8 and later)

- Sending one message of up to 255 parts to one number on a chosen SIM.
- Receiving SMS as the default SMS app, also while the app is not running.
- States: ready, sent, delivered, failed and unknown, for each message and kept through crashes and restarts.
- Android's shared message store follows each state.

## Evidence

Rust tests, JVM tests and Android lint run for every change. In new emulators with Android 8, 15 and 16, the library is tested without the SMS role, with it and after losing it: short, long and non-Latin messages, twelve taps at once, a crash, a break while handing over, flight mode (Android 15 and 16), receiving, and a forged message from another app.

## Not proven

- No test on a real phone, with a real SIM or carrier, or with two SIMs.
- Delivery reports are tested only with invented ones, because the emulator's network sends none.
- No notification for a new message, no MMS, no RCS, no import, no backup and no screens.
- No release, and no check of speed or battery use.
