use messages_android::*;

fn ready() -> RequestNumbers {
    RequestNumbers {
        dispatch: (7, -9),
        thread: 3,
        subscription: 1,
        transport: 0,
        previous: -1,
        require_encryption: false,
        submission: 0,
        role: true,
        permission: true,
        active: [1, 5, -1, -1],
        now_ms: 1_000,
        consent: None,
    }
}
fn consent(r: &RequestNumbers) -> ConsentNumbers {
    ConsentNumbers {
        dispatch: r.dispatch,
        thread: r.thread,
        subscription: r.subscription,
        transport: r.transport,
        previous: r.previous,
        retry: true,
        downgrade: true,
    }
}

#[test]
fn admits_a_plain_sms_on_either_sim() {
    assert_eq!(decide(&ready()), ADMITTED);
    assert_eq!(
        decide(&RequestNumbers {
            subscription: 5,
            ..ready()
        }),
        ADMITTED
    );
}

#[test]
fn every_refusal_has_its_own_number() {
    let cases = [
        (
            RequestNumbers {
                dispatch: (0, 0),
                ..ready()
            },
            1,
        ),
        (
            RequestNumbers {
                thread: 0,
                ..ready()
            },
            1,
        ),
        (
            RequestNumbers {
                thread: -4,
                ..ready()
            },
            1,
        ),
        (
            RequestNumbers {
                role: false,
                ..ready()
            },
            2,
        ),
        (
            RequestNumbers {
                permission: false,
                ..ready()
            },
            3,
        ),
        (
            RequestNumbers {
                subscription: 2,
                ..ready()
            },
            4,
        ),
        (
            RequestNumbers {
                transport: 2,
                ..ready()
            },
            5,
        ),
        (
            RequestNumbers {
                require_encryption: true,
                ..ready()
            },
            6,
        ),
        (
            RequestNumbers {
                previous: 2,
                ..ready()
            },
            7,
        ),
        (
            RequestNumbers {
                submission: 1,
                ..ready()
            },
            8,
        ),
        (
            RequestNumbers {
                submission: 3,
                ..ready()
            },
            8,
        ),
        (
            RequestNumbers {
                submission: 2,
                ..ready()
            },
            9,
        ),
        (
            RequestNumbers {
                submission: 4,
                ..ready()
            },
            10,
        ),
    ];
    for (request, expected) in cases {
        assert_eq!(decide(&request), expected, "{request:?}");
    }
}

#[test]
fn an_unused_sim_place_can_never_be_used() {
    assert_eq!(
        decide(&RequestNumbers {
            subscription: -1,
            ..ready()
        }),
        4
    );
    let none = RequestNumbers {
        subscription: -1,
        active: [-1; 4],
        ..ready()
    };
    assert_eq!(decide(&none), 4);
}

#[test]
fn unknown_numbers_are_refused() {
    for bad in [
        RequestNumbers {
            transport: 3,
            ..ready()
        },
        RequestNumbers {
            transport: -1,
            ..ready()
        },
        RequestNumbers {
            previous: -2,
            ..ready()
        },
        RequestNumbers {
            submission: 5,
            ..ready()
        },
        RequestNumbers {
            now_ms: -1,
            ..ready()
        },
    ] {
        assert_eq!(decide(&bad), UNREADABLE, "{bad:?}");
    }
    let mut odd = consent(&ready());
    odd.transport = 9;
    assert_eq!(
        decide(&RequestNumbers {
            consent: Some(odd),
            ..ready()
        }),
        UNREADABLE
    );
}

#[test]
fn consent_counts_only_for_the_exact_message() {
    let failed = RequestNumbers {
        submission: 4,
        ..ready()
    };
    let yes = consent(&failed);
    assert_eq!(
        decide(&RequestNumbers {
            consent: Some(yes),
            ..failed
        }),
        ADMITTED
    );
    for other in [
        ConsentNumbers {
            dispatch: (7, 9),
            ..yes
        },
        ConsentNumbers { thread: 4, ..yes },
        ConsentNumbers {
            subscription: 5,
            ..yes
        },
        ConsentNumbers {
            transport: 1,
            ..yes
        },
        ConsentNumbers { previous: 0, ..yes },
        ConsentNumbers {
            retry: false,
            ..yes
        },
    ] {
        assert_eq!(
            decide(&RequestNumbers {
                consent: Some(other),
                ..failed
            }),
            10,
            "{other:?}"
        );
    }
}

#[test]
fn consent_never_opens_an_uncertain_message() {
    let uncertain = RequestNumbers {
        submission: 2,
        ..ready()
    };
    let yes = Some(consent(&uncertain));
    assert_eq!(
        decide(&RequestNumbers {
            consent: yes,
            ..uncertain
        }),
        9
    );
}

#[test]
fn only_javas_true_grants() {
    let call = |role: u8, permission: u8| {
        let none = std::ptr::null_mut();
        Java_com_goreecloud_messages_carrier_NativeAdmission_admit(
            none, none, 7, 9, 3, 1, 0, -1, 0, 0, role, permission, 1, -1, -1, -1, 1_000, 0, 0, 0,
            0, 0, 0, 0, 0, 0,
        )
    };
    assert_eq!(call(1, 1), ADMITTED);
    assert_eq!(call(0, 1), 2);
    assert_eq!(call(2, 1), 2);
    assert_eq!(call(1, 255), 3);
}
