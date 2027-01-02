# Changelogs

There is no release yet.

## January 2, 2027

- New Android library that sends and receives SMS as the default SMS app, on a chosen SIM.
- Every message is recorded before it is sent, so a crash or several taps never send it twice. Unclear messages are never sent again by themselves.
- Android now asks the Rust rules before every message. Without them nothing is sent.
- Tests in new emulators with Android 8, 15 and 16.

## December 28, 2026

- Rules for sending: SMS role, permission, SIM, encryption and a yes that fits one exact message.
- First version of the rules: carrier transports, the five places, archive, spam and trash, and one-time codes.
