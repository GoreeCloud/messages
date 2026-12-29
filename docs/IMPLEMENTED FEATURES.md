# Implemented features

Domain library only: SMS/MMS/RCS identifiers, exact navigation contract, recoverable trash and spam classification, terminal deletion intent, encryption indicator mapping, bounded English ASCII OTP heuristic with redacted Debug. Synthetic unit/integration fixtures. No OS provider, transmission, RCS, media, UI or storage; physical tests pending.

Carrier admission contract: checks default SMS role, permission, active subscription, qualified RCS, fresh conversation-specific encryption evidence, exact dispatch-bound retry/downgrade consent, and refuses uncertain or already submitted delivery. No Android framework, actual dispatch, evidence authentication, durable reservation or user consent UI; all required at adapter boundary.
