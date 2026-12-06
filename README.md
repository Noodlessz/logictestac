# LogicGuard 2.2.0 — Paper 1.21.11

LogicGuard is a packet-aware Paper plugin for Java 21 using PacketEvents 2.14.0 or newer.

## Build

```bash
mvn clean verify
```

Paper API and PacketEvents are provided dependencies. Install PacketEvents separately on the server.

## Movement prediction

The walking engine follows the prediction architecture used by Grim: reconstruct possible player inputs, advance a client-side motion state through acceleration, friction, jump impulse, gravity and drag, resolve candidate movement against collision geometry, then compare the packet position to the closest predicted endpoint. It does not treat movement as a per-packet maximum-distance threshold.

For Minecraft 1.21.11 the predictor models:

- Ground acceleration derived from movement speed and supporting-block friction.
- Air acceleration, sprint state, speed and jump-boost effects.
- 1.21.5+ normalized input shaping used by 1.21.11, including diagonal movement.
- Ground jumps, sprint-jump impulse, gravity, vertical drag and horizontal friction.
- Starting velocity from server velocity events, including knockback.
- Packet-time reconstruction in 50 ms client ticks with a configurable cap.
- Axis-resolved player-box collision checks that skip unloaded chunks rather than loading them.
- Unknown directional input candidates when a recent input observation is unavailable.

The engine is intentionally scoped to ordinary land movement. Creative/spectator flight, gliding, vehicles, fluids, climbing, riptide, levitation and other special movement modes remain exempt until their distinct vanilla physics are modeled. Block collision resolution is conservative and does not claim complete parity with every vanilla block effect, piston interaction, entity push, or all possible server-side attribute modifications. Test on a staging server before enabling setbacks on a production server.

## Packet threading

PacketEvents callbacks only decode packet payloads and enqueue immutable observations. Bukkit player/world queries, movement simulation, notifications and setbacks are processed on the server thread. The queue is bounded.

## Commands

- `/logicguard info`
- `/logicguard reload`
- `logicguard.admin` and `logicguard.notify` permissions (op by default)

## Regression coverage

Movement tests cover normal movement, sprinting, jumping, diagonal input, knockback starting velocity, collision clipping, packet timing caps and invalid state. Existing packet-state, teleport-acknowledgement and configuration tests remain in the suite.

A successful Maven build is not a substitute for live Paper 1.21.11 plus PacketEvents testing under real latency and plugin combinations.
