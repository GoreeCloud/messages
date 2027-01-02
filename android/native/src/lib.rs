//! Android entry point for `messages_core::admission`. It translates and decides nothing itself.
//!
//! Only numbers cross the boundary, so no Java object is ever touched, no pointer is read and no
//! third-party JNI crate is needed. Every value this file does not recognize ends in a refusal.
#![deny(unsafe_code)]

use messages_core::admission::{admit, CarrierState, Consent, Denial, Intent, Submission};
use messages_core::CarrierTransport;
use std::ffi::c_void;

/// The only answer that permits a send. Every other number, known or not, refuses it.
pub const ADMITTED: i32 = 0;
/// A number did not match any known value. Raised here, before the rules are asked.
pub const UNREADABLE: i32 = 100;

/// Stable numbers shared with `Denial.kt`. Never reuse one for another meaning.
pub fn denial_code(denial: Denial) -> i32 {
    match denial {
        Denial::InvalidIntent => 1,
        Denial::Role => 2,
        Denial::Permission => 3,
        Denial::Subscription => 4,
        Denial::RcsUnavailable => 5,
        Denial::Encryption => 6,
        Denial::Downgrade => 7,
        Denial::AlreadySubmitted => 8,
        Denial::UnknownDelivery => 9,
        Denial::RetryConsent => 10,
    }
}

fn transport(code: i32) -> Option<CarrierTransport> {
    match code {
        0 => Some(CarrierTransport::Sms),
        1 => Some(CarrierTransport::Mms),
        2 => Some(CarrierTransport::Rcs),
        _ => None,
    }
}

/// Outer `None`: unreadable. Inner `None`: there was no earlier transport.
fn previous(code: i32) -> Option<Option<CarrierTransport>> {
    if code == -1 {
        Some(None)
    } else {
        transport(code).map(Some)
    }
}

fn submission(code: i32) -> Option<Submission> {
    match code {
        0 => Some(Submission::Ready),
        1 => Some(Submission::Submitted),
        2 => Some(Submission::Unknown),
        3 => Some(Submission::Delivered),
        4 => Some(Submission::FailedDefinitive),
        _ => None,
    }
}

/// An all-zero identifier means "none" and becomes an empty one, which the rules refuse.
fn dispatch_id(high: i64, low: i64) -> String {
    if high == 0 && low == 0 {
        String::new()
    } else {
        format!("{high:016x}{low:016x}")
    }
}

/// Android conversation numbers start at 1.
fn conversation_id(thread: i64) -> String {
    if thread > 0 {
        thread.to_string()
    } else {
        String::new()
    }
}

/// What a person agreed to, with everything that ties the agreement to one message.
#[derive(Clone, Copy, Debug)]
pub struct ConsentNumbers {
    pub dispatch: (i64, i64),
    pub thread: i64,
    pub subscription: i32,
    pub transport: i32,
    pub previous: i32,
    pub retry: bool,
    pub downgrade: bool,
}

/// One request in numbers, as Android passes it.
#[derive(Clone, Copy, Debug)]
pub struct RequestNumbers {
    pub dispatch: (i64, i64),
    pub thread: i64,
    pub subscription: i32,
    pub transport: i32,
    pub previous: i32,
    pub require_encryption: bool,
    pub submission: i32,
    pub role: bool,
    pub permission: bool,
    /// Active SIM subscriptions. Unused places hold -1, which no request can match.
    pub active: [i32; 4],
    pub now_ms: i64,
    pub consent: Option<ConsentNumbers>,
}

/// RCS has no qualified adapter on Android yet, so this passes none and the rules refuse RCS.
pub fn decide(request: &RequestNumbers) -> i32 {
    let (Some(transport_kind), Some(previous_kind), Some(submission), Ok(now_ms)) = (
        transport(request.transport),
        previous(request.previous),
        submission(request.submission),
        u64::try_from(request.now_ms),
    ) else {
        return UNREADABLE;
    };
    let dispatch = dispatch_id(request.dispatch.0, request.dispatch.1);
    let conversation = conversation_id(request.thread);

    let consent_ids = request.consent.map(|c| {
        (
            dispatch_id(c.dispatch.0, c.dispatch.1),
            conversation_id(c.thread),
        )
    });
    let consent = match (&request.consent, &consent_ids) {
        (Some(c), Some((dispatch_id, conversation_id))) => {
            let (Some(transport), Some(previous)) = (transport(c.transport), previous(c.previous))
            else {
                return UNREADABLE;
            };
            Some(Consent {
                dispatch_id,
                conversation_id,
                subscription: c.subscription,
                transport,
                previous,
                retry: c.retry,
                downgrade: c.downgrade,
            })
        }
        _ => None,
    };

    let intent = Intent {
        dispatch_id: &dispatch,
        conversation_id: &conversation,
        subscription: request.subscription,
        transport: transport_kind,
        previous: previous_kind,
        require_encryption: request.require_encryption,
    };
    let state = CarrierState {
        role: request.role,
        permission: request.permission,
        active: &request.active,
        rcs_qualified: &[],
        evidence: &[],
    };
    match admit(&intent, &state, submission, consent.as_ref(), now_ms) {
        Ok(()) => ADMITTED,
        Err(denial) => denial_code(denial),
    }
}

/// `NativeAdmission.admit` in Kotlin. The first two arguments are always sent by Java and unused.
/// The exported name is the only reason for the exception below. There is no `unsafe` block here.
#[allow(unsafe_code, clippy::too_many_arguments)]
#[no_mangle]
pub extern "system" fn Java_com_goreecloud_messages_carrier_NativeAdmission_admit(
    _env: *mut c_void,
    _this: *mut c_void,
    dispatch_high: i64,
    dispatch_low: i64,
    thread: i64,
    subscription: i32,
    transport: i32,
    previous: i32,
    require_encryption: u8,
    submission: i32,
    role: u8,
    permission: u8,
    active_0: i32,
    active_1: i32,
    active_2: i32,
    active_3: i32,
    now_ms: i64,
    has_consent: u8,
    consent_dispatch_high: i64,
    consent_dispatch_low: i64,
    consent_thread: i64,
    consent_subscription: i32,
    consent_transport: i32,
    consent_previous: i32,
    consent_retry: u8,
    consent_downgrade: u8,
) -> i32 {
    decide(&RequestNumbers {
        dispatch: (dispatch_high, dispatch_low),
        thread,
        subscription,
        transport,
        previous,
        require_encryption: require_encryption != 0,
        submission,
        // Java's true is exactly 1. Anything else does not grant.
        role: role == 1,
        permission: permission == 1,
        active: [active_0, active_1, active_2, active_3],
        now_ms,
        consent: (has_consent == 1).then_some(ConsentNumbers {
            dispatch: (consent_dispatch_high, consent_dispatch_low),
            thread: consent_thread,
            subscription: consent_subscription,
            transport: consent_transport,
            previous: consent_previous,
            retry: consent_retry == 1,
            downgrade: consent_downgrade == 1,
        }),
    })
}
