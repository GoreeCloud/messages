use messages_core::*;

#[test]
fn navigation_order_is_exact() {
    assert_eq!(
        NAVIGATION,
        [
            Navigation::Chats,
            Navigation::Archive,
            Navigation::Trash,
            Navigation::Spam,
            Navigation::Settings
        ]
    );
}
#[test]
fn trash_restores_original_inbox() {
    for inbox in [Inbox::Chats, Inbox::Archive, Inbox::Spam] {
        let active = Conversation::Active(inbox);
        let trash = active.apply(Action::MoveToTrash).unwrap();
        assert_eq!(trash.destination(), Some(Navigation::Trash));
        assert_eq!(trash.apply(Action::Restore), Ok(active));
    }
}
#[test]
fn spam_requires_explicit_reclassification() {
    let spam = Conversation::Active(Inbox::Chats)
        .apply(Action::MarkSpam)
        .unwrap();
    assert_eq!(spam.destination(), Some(Navigation::Spam));
    assert!(spam.apply(Action::Archive).is_err());
    assert_eq!(
        spam.apply(Action::NotSpam),
        Ok(Conversation::Active(Inbox::Chats))
    );
}
#[test]
fn permanent_delete_only_from_trash_and_terminal() {
    let active = Conversation::Active(Inbox::Chats);
    assert!(active.apply(Action::ConfirmPermanentDelete).is_err());
    let deleted = active
        .apply(Action::MoveToTrash)
        .unwrap()
        .apply(Action::ConfirmPermanentDelete)
        .unwrap();
    assert_eq!(deleted.destination(), None);
    for action in [
        Action::Restore,
        Action::Archive,
        Action::Unarchive,
        Action::MarkSpam,
        Action::NotSpam,
        Action::MoveToTrash,
        Action::ConfirmPermanentDelete,
    ] {
        assert!(deleted.apply(action).is_err());
    }
}
#[test]
fn archive_is_not_trash_or_spam() {
    let a = Conversation::Active(Inbox::Chats)
        .apply(Action::Archive)
        .unwrap();
    assert_eq!(a.destination(), Some(Navigation::Archive));
    assert_eq!(
        a.apply(Action::Unarchive),
        Ok(Conversation::Active(Inbox::Chats))
    );
    assert!(a.apply(Action::Restore).is_err());
}
#[test]
fn carrier_boundary() {
    for (s, t) in [
        ("sms", CarrierTransport::Sms),
        ("mms", CarrierTransport::Mms),
        ("rcs", CarrierTransport::Rcs),
    ] {
        assert_eq!(CarrierTransport::parse(s), Some(t));
    }
    for s in ["matrix", "data", "signal", "whatsapp", "SMS", ""] {
        assert_eq!(CarrierTransport::parse(s), None);
    }
}
#[test]
fn encryption_never_invented() {
    for t in [CarrierTransport::Sms, CarrierTransport::Mms] {
        for evidence in [false, true] {
            assert_eq!(encryption(t, evidence), Encryption::Unencrypted);
        }
    }
    assert_eq!(
        encryption(CarrierTransport::Rcs, false),
        Encryption::Unknown
    );
    assert_eq!(
        encryption(CarrierTransport::Rcs, true),
        Encryption::EndToEnd
    );
}
#[test]
fn otp_positive_and_redaction() {
    for (text, expected) in [
        ("Your verification code is 482619.", "482619"),
        ("OTP: 012345", "012345"),
        ("one-time password = 1357", "1357"),
        ("Security code: 87654321", "87654321"),
    ] {
        let otp = recognize_otp(text).unwrap();
        assert_eq!(otp.reveal(), expected);
        assert_eq!(format!("{otp:?}"), "Otp([redacted])");
    }
}
#[test]
fn otp_rejects_ambiguity_and_urls() {
    for text in [
        "Order 123456",
        "OTP 123",
        "OTP 123456789",
        "notp 123456",
        "otp123456",
        "OTP 123456 and 7890",
        "OTP 123456.78",
        "OTP 123456-78",
        "OTP 123456abc",
        "OTP: 123456 https://example.invalid",
        "OTP 123456 www.example.invalid",
        "OTP 123456. Verification code 654321",
        "OTP １２３４５６",
        "OTP 123456 é",
    ] {
        assert!(recognize_otp(text).is_none(), "{text}");
    }
    assert!(recognize_otp(&"x".repeat(4097)).is_none());
}
