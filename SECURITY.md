# Security

Report a vulnerability privately through [GoreeCloud Support](https://github.com/GoreeCloud/support/security/advisories/new) (GitHub account required). Please do not open a public issue for secrets, family content or an unfixed problem.

## What the code protects

- **No double message.** A message is claimed on disk before Android gets it. After a crash or a lost answer it counts as "unknown" and is not sent again by itself.
- **No message without the right to send.** SMS role, permission and active SIM are read for every decision and again right before the radio. If the Rust rules cannot be loaded, nothing is sent.
- **No silent change.** Text, recipient, SIM and conversation are tied to the message by a SHA-256 fingerprint. A changed draft is refused.
- **No false safety.** A message that demands encryption is refused, because SMS has none. RCS is refused until a real adapter proves its encryption.
- **No forged messages from other apps.** Only the Android system can deliver an SMS to the receiver. Answers about sent messages reach a receiver that other apps cannot call.
- **No private data in logs.** Text and numbers are hidden in every printed form.

## Limits

- Messages are in Android's shared message store. Every app with the SMS permission can read them, and no app can change that.
- The sender's number of an SMS can be forged by others. Nothing here verifies it.
- Recognizing a one-time code is a guess, not proof of who sent it.
- There is no cryptography in this code apart from the fingerprint.
