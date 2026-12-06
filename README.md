# LogicGuard 2.1.0 — Paper 1.21.11

LogicGuard is a packet-aware Paper plugin focused on **logic validation and conservative movement prediction**. It is built for Java 21 and uses PacketEvents for raw client packet inspection.

## Requirements

- Paper 1.21.11
- Java 21
- PacketEvents **2.14.0 or newer** with support for Minecraft 1.21.11

PacketEvents is a required runtime dependency (`depend: [packetevents]`). Put the PacketEvents plugin JAR and LogicGuard JAR in `plugins/`, then restart the server.

## Build

From the project directory, with Maven and JDK 21 installed:

```bash
mvn clean verify
```

The plugin JAR is created at `target/logicguard-2.1.0.jar`.

Copy it to the server's `plugins/` directory. PacketEvents is not shaded into LogicGuard; it must be installed as its own plugin.

## Commands and permissions

- `/logicguard info` — version, tracked player count, queue depth, and dropped observations.
- `/logicguard reload` — reloads `plugins/LogicGuard/config.yml`.
- `logicguard.admin` — admin commands (default: op).
- `logicguard.notify` — staff violation notifications (default: op).

## Checks included

### Packet-level logic checks

- `logic.enabled` is a master switch for held-slot, entity-action, and teleport-ack invariants. Movement packet validation is controlled separately.
- **HeldSlot**: validates hotbar indexes (`0..8`) and rejects a packet selecting the slot that is already selected.
- **EntityAction**: rejects duplicate start/stop sprinting and sneaking state transitions.
- **TeleportAck**: tracks outbound server position-correction IDs and rejects unknown or duplicate client acknowledgements. Tracking pauses safely if an abnormal number of confirmations remain outstanding, rather than evicting valid IDs.
- **MovementPacket / RotationPacket**: rejects non-finite position/rotation values and coordinates/pitch outside configured protocol-safe bounds, including rotation-only packets.

Packet listener callbacks never call Bukkit APIs. They only parse packet data and enqueue immutable observations. Bukkit state, notifications, and setbacks run on the server thread. The queue is bounded to prevent an inbound packet flood from causing unbounded memory growth.

### Movement checks

- Raw position packets are checked against a conservative kinematic envelope.
- The envelope accounts for packet timing, speed and jump effects, recent server-applied velocity impulses, and time-scaled tolerances. Per-packet buffers scale with elapsed time so a higher packet rate does not multiply the tolerance.
- Repeated violations decay over time and can trigger a setback to the last accepted packet position.
- Creative, spectator, flight, glide, vehicle, swimming, fluid, riptide, and levitation movement is exempted from the walking envelope.
- Downward speed is not capped, because legitimate falling can approach terminal velocity.
- Candidate endpoints are checked with the player bounding box against Paper world collision queries; checks skip unloaded chunks rather than forcing chunk loads. The check is endpoint-only to avoid false positives from legitimate step-up movement.
- Knockback allowance is sourced from `PlayerVelocityEvent` impulses and decays over time; ordinary running velocity is not incorrectly counted as an extra movement allowance.

## Important limitations (read before production use)

This is a functioning **beta source release of a packet-aware baseline**, not a claim of parity with mature anticheats or a complete reimplementation of the exact 1.21.11 vanilla movement solver. The movement engine is a conservative kinematic envelope, not a tick-by-tick recreation of Minecraft's collision, acceleration, friction, step-height, block-shape, fluid, vehicle, and client-input physics. The current implementation does not have combat checks.

The same-slot held-item example is observed at the packet layer. The sprint/sneak transition checks use raw entity-action packets. Other plugins that manipulate a player's sprint/sneak state or held slot directly can affect these invariants; event hooks resynchronise the tracked values for normal Bukkit changes.

Setback positions are the most recent movement packet positions that passed the configured envelope and endpoint collision guard. Packets received during join/teleport grace update the timing baseline but never become a setback point. Setback positions are not guaranteed safe in every edge case (for example, highly custom world mechanics). Begin with the defaults on a test server, review staff alerts, and tune for your movement plugins before enabling setbacks on a live public server.

## Test coverage

`mvn clean verify` runs unit tests for the kinematic envelope, packet-state invariants, teleport acknowledgement tracking, and config validation, including speed effects, directional server-velocity compensation, timing caps, invalid numeric state, duplicate action transitions, repeated acknowledgements, and tracker overflow behavior. These tests do not replace integration testing on an actual Paper 1.21.11 server with PacketEvents installed. A live-server test is still needed for plugin load order, packet interception, plugin compatibility, and observed movement under real latency.

## Suggested next milestone

A complete vanilla predictor would need per-client tick/input reconstruction, version-pinned movement constants, block collision-shape iteration, fluids, attributes/effects, step-up logic, server teleport reconciliation, and a replay harness fed with captured vanilla movement traces. LogicGuard keeps packet capture, player state, and movement evaluation separate so that deeper simulation can be added without rewriting the checks.

## Validation status for this source snapshot

The source was reviewed against the Paper 1.21.11 and PacketEvents 2.14.0 API documentation. The pure-Java movement and packet-state components were compiled with JDK 21 and their unit-test methods were exercised in a lightweight local test harness. The Maven build and live-server integration suite could not be run in the authoring environment because Maven and the resolved Paper/PacketEvents artifacts were unavailable. Do not treat this as a verified production binary: run `mvn clean verify` and test on a disposable Paper 1.21.11 server before deploying.
