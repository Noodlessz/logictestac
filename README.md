# LogicGuard 2.4.0 — Paper 1.21.11

LogicGuard is a packet-aware Paper plugin for Java 21 using PacketEvents 2.14.0 or newer. It combines packet invariant checks with a conservative, collision-aware predictor for ordinary on-foot movement.

## Release posture

**The safe default is observe-only.** LogicGuard reports movement anomalies but does not automatically teleport players. The movement model is not a complete recreation of the Minecraft 1.21.11 client, and special movement modes are intentionally exempt until they have dedicated, verified integrators.

Do not use this plugin as the sole basis for punitive actions, bans, or production setbacks. Review notifications and server logs, and test against your own server configuration.

## Requirements

- Paper 1.21.11
- Java 21
- PacketEvents 2.14.0 or newer, installed separately and compatible with the Paper build

## Build

```bash
mvn --batch-mode --no-transfer-progress clean verify
```

Paper API and PacketEvents are provided dependencies. They are not bundled into the plugin JAR.

## Install

1. Build with the command above.
2. Install a matching PacketEvents build on the server.
3. Copy `target/logicguard-2.4.0.jar` into the Paper server's `plugins` directory.
4. Start the server and inspect the startup log for dependency and registration errors.
5. Keep `movement.enforcement-mode: observe` and `setback.enabled: false` while validating.

The plugin requires PacketEvents and disables itself if the dependency/API is unavailable.

## Configuration and enforcement

The two controls below are deliberately independent:

```yaml
movement:
  enabled: true
  enforcement-mode: observe # observe | setback

setback:
  enabled: false
```

Setbacks are active only when **both** conditions are explicitly set:

```yaml
movement:
  enforcement-mode: setback

setback:
  enabled: true
```

An absent or unrecognized enforcement mode fails closed to observe-only. This preserves the safe behavior when upgrading an existing server config that may still contain the old `setback.enabled: true` default. Enabling setbacks is an operator decision and should happen only after a controlled staging run with the actual plugin stack, latency profile, and representative player movement.

Use `/logicguard info` to inspect tracked players, queue depth, dropped observations, and the current enforcement mode. Use `/logicguard reload` to reload configuration.

## What is currently checked

- Held hotbar slot range and redundant slot transitions
- Duplicate sprint/sneak state transitions
- Teleport confirmation invariants
- Finite movement coordinates and configured protocol bounds
- A bounded walking prediction over reconstructed client ticks, with input/sprint/sneak alternatives
- Paper collision-shape clipping and an endpoint collision guard
- Server velocity events as starting-velocity hypotheses

Packet callbacks enqueue immutable observations; Bukkit world/player operations are processed on the server thread. The queue is bounded and dropped observations are counted for operator visibility.

## Known accuracy limits

This release does **not** claim complete vanilla physics parity. These modes are classified and exempt from the walking predictor because dedicated verified integrators are not yet present:

- Water and lava movement/flow
- Vehicles and boats
- Elytra/gliding and riptide
- Ladders, vines, and other climbing
- Slime bounce and piston displacement
- Other special block, entity-pushing, and server/plugin-modified movement

Collision handling uses Paper's world collision API and is not a byte-for-byte implementation of the client collision engine. Packet/input reconciliation is bounded, not exhaustive. Plugin-specific attributes and modifiers can still require compatibility work. The predictor should therefore be treated as a conservative signal, not definitive proof of cheating.

## Production rollout checklist

- Run `mvn clean verify` and retain the CI result for the exact release commit.
- Test plugin enable/disable, joins, quits, respawns, teleports, world changes, and reloads on Paper 1.21.11.
- Run a staging server with PacketEvents and the complete production plugin list.
- Exercise ordinary walking, sprinting, jumping, knockback, collision edges, block transitions, high latency, jitter, packet loss, and server tick lag.
- Confirm special movement modes are not incorrectly judged by walking physics.
- Monitor queue depth and dropped observations under expected peak concurrency.
- Keep observe-only until false positives have been understood and accepted.
- Enable setbacks only after a human operator reviews staging evidence; maintain a rollback path.

Automated Maven tests do not replace a live Paper/PacketEvents integration run. No live-server certification is implied by a successful build.
