use messages_core::{admission::*, CarrierTransport::*};
fn intent() -> Intent<'static> {
    Intent {
        dispatch_id: "fixture-1",
        conversation_id: "fixture-chat",
        subscription: 2,
        transport: Sms,
        previous: None,
        require_encryption: false,
    }
}
fn state() -> CarrierState<'static> {
    CarrierState {
        role: true,
        permission: true,
        active: &[2],
        rcs_qualified: &[2],
        evidence: &[],
    }
}
fn consent() -> Consent<'static> {
    Consent {
        dispatch_id: "fixture-1",
        conversation_id: "fixture-chat",
        subscription: 2,
        transport: Sms,
        previous: None,
        retry: true,
        downgrade: true,
    }
}
#[test]
fn admitted_sms() {
    assert_eq!(
        admit(&intent(), &state(), Submission::Ready, None, 10),
        Ok(())
    );
}
#[test]
fn role_permission_sim_fail_closed() {
    assert_eq!(
        admit(
            &intent(),
            &CarrierState {
                role: false,
                ..state()
            },
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Role)
    );
    assert_eq!(
        admit(
            &intent(),
            &CarrierState {
                permission: false,
                ..state()
            },
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Permission)
    );
    assert_eq!(
        admit(
            &intent(),
            &CarrierState {
                active: &[1],
                ..state()
            },
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Subscription)
    );
    assert_eq!(
        admit(
            &Intent {
                subscription: -1,
                ..intent()
            },
            &state(),
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Subscription)
    );
}
#[test]
fn unknown_and_submitted_never_retry() {
    for (s, d) in [
        (Submission::Unknown, Denial::UnknownDelivery),
        (Submission::Submitted, Denial::AlreadySubmitted),
        (Submission::Delivered, Denial::AlreadySubmitted),
    ] {
        assert_eq!(admit(&intent(), &state(), s, Some(&consent()), 10), Err(d));
    }
}
#[test]
fn retry_requires_exact_confirmation() {
    assert_eq!(
        admit(&intent(), &state(), Submission::FailedDefinitive, None, 10),
        Err(Denial::RetryConsent)
    );
    assert_eq!(
        admit(
            &intent(),
            &state(),
            Submission::FailedDefinitive,
            Some(&Consent {
                dispatch_id: "wrong",
                ..consent()
            }),
            10
        ),
        Err(Denial::RetryConsent)
    );
    assert_eq!(
        admit(
            &intent(),
            &state(),
            Submission::FailedDefinitive,
            Some(&consent()),
            10
        ),
        Ok(())
    );
}
#[test]
fn downgrade_requires_bound_confirmation() {
    let i = Intent {
        previous: Some(Rcs),
        ..intent()
    };
    assert_eq!(
        admit(&i, &state(), Submission::Ready, None, 10),
        Err(Denial::Downgrade)
    );
    assert_eq!(
        admit(&i, &state(), Submission::Ready, Some(&consent()), 10),
        Err(Denial::Downgrade)
    );
    assert_eq!(
        admit(
            &i,
            &state(),
            Submission::Ready,
            Some(&Consent {
                previous: Some(Rcs),
                ..consent()
            }),
            10
        ),
        Ok(())
    );
    assert_eq!(
        admit(
            &Intent {
                require_encryption: true,
                ..i
            },
            &state(),
            Submission::Ready,
            Some(&Consent {
                previous: Some(Rcs),
                ..consent()
            }),
            10
        ),
        Err(Denial::Encryption)
    );
}
#[test]
fn rcs_requires_current_conversation_evidence() {
    let i = Intent {
        transport: Rcs,
        require_encryption: true,
        ..intent()
    };
    let evidence = [Evidence {
        subscription: 2,
        conversation_id: "fixture-chat",
        observed_ms: 5,
        expires_ms: 20,
    }];
    let s = CarrierState {
        evidence: &evidence,
        ..state()
    };
    assert_eq!(admit(&i, &s, Submission::Ready, None, 10), Ok(()));
    assert_eq!(
        admit(&i, &s, Submission::Ready, None, 20),
        Err(Denial::Encryption)
    );
    assert_eq!(
        admit(&i, &s, Submission::Ready, None, 4),
        Err(Denial::Encryption)
    );
    assert_eq!(
        admit(
            &Intent {
                conversation_id: "wrong",
                ..i
            },
            &s,
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Encryption)
    );
    assert_eq!(
        admit(
            &i,
            &CarrierState {
                rcs_qualified: &[],
                ..s
            },
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::RcsUnavailable)
    );
}
#[test]
fn reject_blank_dispatch_identity_and_overlong_evidence() {
    assert_eq!(
        admit(
            &Intent {
                dispatch_id: " ",
                ..intent()
            },
            &state(),
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::InvalidIntent)
    );
    let e = [Evidence {
        subscription: 2,
        conversation_id: "fixture-chat",
        observed_ms: 0,
        expires_ms: 600001,
    }];
    assert_eq!(
        admit(
            &Intent {
                transport: Rcs,
                require_encryption: true,
                ..intent()
            },
            &CarrierState {
                evidence: &e,
                ..state()
            },
            Submission::Ready,
            None,
            10
        ),
        Err(Denial::Encryption)
    );
}
