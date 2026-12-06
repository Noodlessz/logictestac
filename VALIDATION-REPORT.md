# LogicGuard 2.4.0 — Validation report

## Automated verification

- GitHub Actions workflow: [Maven verify](https://github.com/Noodlessz/logictestac/actions/runs/47689843291)
- Verified commit: `a2310c0e689e393037828b19adb7fe91e4d2d45e`
- Runtime: GitHub Actions Ubuntu runner with Temurin Java 21
- Command: `mvn --batch-mode --no-transfer-progress clean verify`
- Result: **passed** (compile, test, and Maven verify lifecycle completed successfully)
- Additional regression coverage: fail-closed enforcement policy tests for missing, invalid, observe-only, and explicitly opted-in setback modes.

## Live validation not completed

No live Paper 1.21.11 + PacketEvents staging server was available during this change. The following still require an operator-controlled test environment:

- Plugin startup/shutdown and packet listener lifecycle on the target Paper build
- Real client movement differential testing, including special modes and collision edge cases
- Latency, jitter, packet loss, and server tick-lag testing
- Compatibility with the complete production plugin stack
- False-positive observation over a representative player population

## Release status

This is a **production-safety hardening update**, not a certification of complete Minecraft physics parity. The supported movement predictor remains conservative walking-only validation. Water/lava, vehicles, elytra, ladders/climbing, riptide, slime bounce, piston displacement, and other special modes remain exempt. Paper's collision API is not a byte-for-byte client collision implementation.

Automatic setbacks are disabled by default. They require both `movement.enforcement-mode: setback` and `setback.enabled: true`. Keep observe-only mode enabled until the live validation checklist in README.md has passed on a representative staging server.
