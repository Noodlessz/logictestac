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


## Grim 2.0 simulation metric alignment

The movement configuration now exposes Grim 2.0's published Simulation defaults:

- Offset flag threshold: `0.001` blocks
- Immediate-setback offset: `0.1` blocks
- Cumulative advantage threshold: `1.0`
- Advantage ceiling: `4.0`
- Setback violation-level threshold: `1`
- Advantage decay multiplier: `0.999`

LogicGuard applies these to the closest residual returned by its own bounded movement predictor. Its `prediction-tolerance: 0.10` remains a separate candidate-acceptance envelope; it is not Grim's threshold. These settings align the numeric policy, not the underlying prediction mathematics. LogicGuard's current walking-only model and Paper collision adapter are not Grim's full client-version-specific physics/world-replication engine.

The defaults remain observe-only because a 0.001-block flag threshold can produce false positives when used with an incomplete predictor. Automatic setbacks still require both explicit enforcement switches and have not been validated on a live staging server.

Grim's separate Knockback, Reach, Timer, NoSlow, and other check thresholds are **not implemented as equivalent LogicGuard checks**. Knockback impulses currently seed movement velocity; that is not the same as Grim's dedicated knockback check. Reach and timer checks likewise have no corresponding implementation here, so their Grim values are intentionally not copied into inert configuration keys.
