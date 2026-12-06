# Production readiness notes — LogicGuard 2.4.0

## Current release posture

- Default enforcement is observe-only.
- Automatic setbacks require both `movement.enforcement-mode: setback` and `setback.enabled: true`.
- Missing and invalid modes fail closed to observe-only.
- The walking predictor is not complete vanilla client physics parity; special movement modes are exempt.
- Paper's collision API is used; client-equivalent collision iteration is not implemented.

## Release gates still requiring an operator environment

The project does not have a bundled Paper server, PacketEvents runtime, or a representative production plugin stack in CI. Before enabling setbacks, a server operator must run the live validation checklist in README.md on a disposable Paper 1.21.11 staging server, including latency/jitter and plugin-compatibility scenarios.

A green Maven build only establishes compile/test success for the checked-in test suite. It does not certify packet timing, false-positive rates, collision parity, or live plugin compatibility.
