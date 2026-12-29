//! Pure send admission. Platform adapters must authenticate evidence and atomically reserve dispatch.
use crate::CarrierTransport;

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Submission {
    Ready,
    Submitted,
    Unknown,
    Delivered,
    FailedDefinitive,
}
#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum Denial {
    InvalidIntent,
    Role,
    Permission,
    Subscription,
    RcsUnavailable,
    Encryption,
    Downgrade,
    AlreadySubmitted,
    UnknownDelivery,
    RetryConsent,
}
pub struct Intent<'a> {
    pub dispatch_id: &'a str,
    pub conversation_id: &'a str,
    pub subscription: i32,
    pub transport: CarrierTransport,
    pub previous: Option<CarrierTransport>,
    pub require_encryption: bool,
}
pub struct Evidence<'a> {
    pub subscription: i32,
    pub conversation_id: &'a str,
    pub observed_ms: u64,
    pub expires_ms: u64,
}
pub struct Consent<'a> {
    pub dispatch_id: &'a str,
    pub conversation_id: &'a str,
    pub subscription: i32,
    pub transport: CarrierTransport,
    pub previous: Option<CarrierTransport>,
    pub retry: bool,
    pub downgrade: bool,
}
pub struct CarrierState<'a> {
    pub role: bool,
    pub permission: bool,
    pub active: &'a [i32],
    pub rcs_qualified: &'a [i32],
    pub evidence: &'a [Evidence<'a>],
}
/// No I/O. This result is not a token; recheck role, permission and SIM at send boundary.
/// Caller owns authenticated evidence and durable compare-and-set dispatch state.
pub fn admit(
    intent: &Intent<'_>,
    state: &CarrierState<'_>,
    submission: Submission,
    consent: Option<&Consent<'_>>,
    now_ms: u64,
) -> Result<(), Denial> {
    use CarrierTransport::*;
    match submission {
        Submission::Unknown => return Err(Denial::UnknownDelivery),
        Submission::Submitted | Submission::Delivered => return Err(Denial::AlreadySubmitted),
        _ => {}
    }
    if intent.dispatch_id.trim().is_empty() || intent.conversation_id.trim().is_empty() {
        return Err(Denial::InvalidIntent);
    }
    if !state.role {
        return Err(Denial::Role);
    }
    if !state.permission {
        return Err(Denial::Permission);
    }
    if intent.subscription < 0 || !state.active.contains(&intent.subscription) {
        return Err(Denial::Subscription);
    }
    if intent.transport == Rcs && !state.rcs_qualified.contains(&intent.subscription) {
        return Err(Denial::RcsUnavailable);
    }
    let encrypted = intent.transport == Rcs
        && state.evidence.iter().any(|e| {
            e.subscription == intent.subscription
                && e.conversation_id == intent.conversation_id
                && e.observed_ms <= now_ms
                && now_ms < e.expires_ms
                && e.expires_ms
                    .checked_sub(e.observed_ms)
                    .is_some_and(|age| age <= 600_000)
        });
    if intent.require_encryption && !encrypted {
        return Err(Denial::Encryption);
    }
    let bound = consent.filter(|c| {
        c.dispatch_id == intent.dispatch_id
            && c.conversation_id == intent.conversation_id
            && c.subscription == intent.subscription
            && c.transport == intent.transport
            && c.previous == intent.previous
    });
    if intent.previous == Some(Rcs)
        && intent.transport != Rcs
        && !bound.is_some_and(|c| c.downgrade)
    {
        return Err(Denial::Downgrade);
    }
    if submission == Submission::FailedDefinitive && !bound.is_some_and(|c| c.retry) {
        return Err(Denial::RetryConsent);
    }
    Ok(())
}
