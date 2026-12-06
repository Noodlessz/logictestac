# LogicGuard 2.3.0 — Paper 1.21.11

LogicGuard is a packet-aware Paper plugin for Java 21 using PacketEvents 2.14.0 or newer.

## Build

```bash
mvn clean verify
```

Paper API and PacketEvents are provided dependencies. Install PacketEvents separately on the server.

## Movement architecture

The movement pipeline is deliberately split into six responsibilities:

1. **Version-pinned physics.** The walking integrator applies directional input shaping, ground/air acceleration, sprint, jump impulse, gravity, drag, friction, potion modifiers, and server velocity impulses. The formulas and constants are isolated in `MovementEngine`; adding a new Minecraft version should mean adding and testing a version profile rather than silently changing old behavior.
2. **Prediction hypotheses.** `MovementEngine.evaluateAll` branches across legal directional/jump inputs on every reconstructed client tick, including changes between ticks and packet-observed versus server-observed sprint/sneak state. A bounded beam prevents exponential work; endpoint-compatible branches are passed to `PredictionReconciler`, which retains distinct motion states, deduplicates equivalents, and caps the global set. Incompatible velocities are never averaged into a made-up state.
3. **Collision resolution.** The Paper adapter resolves the player's bounding box against the world's collision API, clips movement axis-by-axis, attempts a step path when allowed, and refuses to load chunks just to validate movement. Unloaded geometry is treated as unknown, not as empty space.
4. **Packet timing.** Packet callbacks attach monotonic receive timestamps and enqueue immutable observations. The main thread ignores stale pre-teleport packets, bounds the queue, reconstructs elapsed 50 ms client ticks, and caps long gaps so a burst cannot create unlimited simulation work. Input and rotation are treated as independently ordered observations rather than assumed to be atomic with position.
5. **Special movement modes.** `MovementEnvironment` classifies flight, spectator, gliding, vehicles, water, lava, swimming, climbing, bubble columns, riptide, levitation, slime bounce, and dead/sleeping states. These modes are explicitly separated from walking physics. Until a mode has its own verified vanilla integrator, it is conservatively exempt rather than incorrectly judged using walking equations. Ice, packed ice, blue ice, honey and supporting-block friction remain represented in the land context. Server velocity events provide the impulse path for knockback and externally applied motion.
6. **Reconciliation.** Every hypothesis that explains a packet survives to the next packet; hypotheses that cannot explain it are pruned. If none survive, the best failed verdict is reported while the previous set is retained, preventing one reordered or anomalous packet from destroying all prediction history.

## Accuracy boundaries

This is a set-based, collision-aware walking predictor and a foundation for per-mode physics. It is **not yet a claim of complete vanilla 1.21.11 parity**. Dedicated integrators are still required for water/lava flow, ladder/vine motion, vehicles, elytra, riptide, slime bounce, piston displacement, entity pushing, cobweb/powder-snow effects, and every server/plugin-specific attribute or movement modifier. The Bukkit collision API is used as the server's collision-shape authority; it is not a byte-for-byte reimplementation of the client's internal collision iteration order. Those remaining cases need dedicated reference fixtures and live-server differential tests before strict setbacks are enabled.

## Packet threading

PacketEvents callbacks only decode packet payloads and enqueue immutable observations. Bukkit player/world queries, movement simulation, notifications and setbacks are processed on the server thread. The queue is bounded.

## Commands

- `/logicguard info`
- `/logicguard reload`
- `logicguard.admin` and `logicguard.notify` permissions (op by default)

## Regression coverage

Tests cover normal movement, sprinting, jumping, diagonal input, knockback starting velocity, collision clipping, packet timing caps, invalid states, hypothesis deduplication/bounds/pruning, and existing packet-state and teleport-acknowledgement behavior.

A successful Maven build is not a substitute for live Paper 1.21.11 plus PacketEvents testing under real latency and plugin combinations.
