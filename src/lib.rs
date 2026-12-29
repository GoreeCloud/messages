//! Carrier-only message domain. No network, database, OS permission or send capability.
#![forbid(unsafe_code)]

use std::fmt;

pub mod admission;

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum CarrierTransport {
    Sms,
    Mms,
    Rcs,
}
impl CarrierTransport {
    pub fn parse(value: &str) -> Option<Self> {
        match value {
            "sms" => Some(Self::Sms),
            "mms" => Some(Self::Mms),
            "rcs" => Some(Self::Rcs),
            _ => None,
        }
    }
}

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum Navigation {
    Chats,
    Archive,
    Trash,
    Spam,
    Settings,
}
pub const NAVIGATION: [Navigation; 5] = [
    Navigation::Chats,
    Navigation::Archive,
    Navigation::Trash,
    Navigation::Spam,
    Navigation::Settings,
];

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum Inbox {
    Chats,
    Archive,
    Spam,
}
/// Trash retains the previous classification; restoring spam never promotes it to Chats.
#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum Conversation {
    Active(Inbox),
    Trash(Inbox),
    PermanentlyDeleted,
}
#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum Action {
    Archive,
    Unarchive,
    MarkSpam,
    NotSpam,
    MoveToTrash,
    Restore,
    ConfirmPermanentDelete,
}
#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub struct InvalidTransition;

impl Conversation {
    pub fn destination(self) -> Option<Navigation> {
        match self {
            Self::Active(Inbox::Chats) => Some(Navigation::Chats),
            Self::Active(Inbox::Archive) => Some(Navigation::Archive),
            Self::Active(Inbox::Spam) => Some(Navigation::Spam),
            Self::Trash(_) => Some(Navigation::Trash),
            Self::PermanentlyDeleted => None,
        }
    }
    /// Pure transition only; does not delete bytes, modify the OS provider or transmit anything.
    pub fn apply(self, action: Action) -> Result<Self, InvalidTransition> {
        use Action::*;
        use Conversation::*;
        match (self, action) {
            (Active(Inbox::Chats), Archive) => Ok(Active(Inbox::Archive)),
            (Active(Inbox::Archive), Unarchive) => Ok(Active(Inbox::Chats)),
            (Active(Inbox::Chats | Inbox::Archive), MarkSpam) => Ok(Active(Inbox::Spam)),
            (Active(Inbox::Spam), NotSpam) => Ok(Active(Inbox::Chats)),
            (Active(previous), MoveToTrash) => Ok(Trash(previous)),
            (Trash(previous), Restore) => Ok(Active(previous)),
            (Trash(_), ConfirmPermanentDelete) => Ok(PermanentlyDeleted),
            _ => Err(InvalidTransition),
        }
    }
}

#[derive(Debug, Clone, Copy, Eq, PartialEq)]
pub enum Encryption {
    Unencrypted,
    Unknown,
    EndToEnd,
}
/// RCS encryption requires real adapter evidence. An SMS/MMS assertion is ignored.
pub fn encryption(transport: CarrierTransport, rcs_e2ee_verified: bool) -> Encryption {
    match transport {
        CarrierTransport::Sms | CarrierTransport::Mms => Encryption::Unencrypted,
        CarrierTransport::Rcs if rcs_e2ee_verified => Encryption::EndToEnd,
        CarrierTransport::Rcs => Encryption::Unknown,
    }
}

/// A borrowed, local-only OTP candidate. Debug output deliberately reveals no digits.
pub struct Otp<'a>(&'a str);
impl fmt::Debug for Otp<'_> {
    fn fmt(&self, out: &mut fmt::Formatter<'_>) -> fmt::Result {
        out.write_str("Otp([redacted])")
    }
}
impl<'a> Otp<'a> {
    /// UI caller must obtain explicit copy consent and apply clipboard privacy controls.
    pub fn reveal(&self) -> &'a str {
        self.0
    }
}

/// Conservative English/ASCII MVP: exactly one contiguous 4–8 digit candidate after
/// an explicit verification phrase. Ambiguous messages and URLs are refused; this is
/// neither sender authentication nor phishing detection. No persistence or I/O.
pub fn recognize_otp(message: &str) -> Option<Otp<'_>> {
    if message.len() > 4096 || !message.is_ascii() {
        return None;
    }
    let lower = message.to_ascii_lowercase();
    if ["http:", "https:", "www.", "://"]
        .iter()
        .any(|s| lower.contains(s))
    {
        return None;
    }
    let markers = [
        "verification code",
        "one-time password",
        "one-time code",
        "security code",
        "otp",
    ];
    let mut result = None;
    for marker in markers {
        for (start, _) in lower.match_indices(marker) {
            let end = start + marker.len();
            if start > 0 && lower.as_bytes()[start - 1].is_ascii_alphanumeric() {
                continue;
            }
            if lower
                .as_bytes()
                .get(end)
                .is_some_and(u8::is_ascii_alphanumeric)
            {
                continue;
            }
            let suffix = &lower[end..];
            let suffix = suffix.trim_start_matches([' ', ':', '=', '\t']);
            let suffix = suffix.strip_prefix("is ").unwrap_or(suffix);
            let digits = suffix.bytes().take_while(u8::is_ascii_digit).count();
            if !(4..=8).contains(&digits) {
                continue;
            }
            if suffix.as_bytes().get(digits).is_some_and(|b| {
                b.is_ascii_alphanumeric()
                    || *b == b'-'
                    || *b == b'.'
                        && suffix
                            .as_bytes()
                            .get(digits + 1)
                            .is_some_and(u8::is_ascii_digit)
            }) {
                continue;
            }
            let offset = lower.len() - suffix.len();
            // Refuse any other digit run of at least four in the entire message.
            let before = &lower[..offset];
            let after = &lower[offset + digits..];
            if [before, after]
                .iter()
                .any(|s| s.split(|c: char| !c.is_ascii_digit()).any(|v| v.len() >= 4))
            {
                continue;
            }
            if result.is_some() {
                return None;
            }
            result = Some(Otp(&message[offset..offset + digits]));
        }
    }
    result
}
