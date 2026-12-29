# GoreeCloud Messages

Every number. Every conversation.

Native carrier-only SMS, MMS and RCS alternative; no independent data messaging. This development repository currently contains a dependency-free Rust domain library only, not an Android app or working telephony adapter. Android Jetpack Compose/Kotlin is planned, with RCS subject to carrier/OEM authorization and interoperability. No installation, release or deployment exists. No family data, external endpoints or credentials are required to test.

Build/test with pinned Rust 1.99.1: `cargo test --locked`, `cargo fmt --check`, `cargo clippy --locked --all-targets -- -D warnings`. See docs for scope, plans and limits. The library does not access SMS, network, files, databases or clipboard. Apache-2.0; no imported source or third-party crate dependencies at this revision. Report security concerns privately at https://github.com/GoreeCloud/support/security/advisories/new.

Carrier admission contract: checks default SMS role, permission, active subscription, qualified RCS, fresh conversation-specific encryption evidence, exact dispatch-bound retry/downgrade consent, and refuses uncertain or already submitted delivery. No Android framework, actual dispatch, evidence authentication, durable reservation or user consent UI; all required at adapter boundary.
