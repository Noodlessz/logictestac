package dev.logicguard.movement;

import java.util.ArrayList;
import java.util.List;

/**
 * A version-pinned walking predictor for the Minecraft 1.21.11 movement path.
 *
 * The engine reconstructs likely directional inputs, applies ground/air acceleration, sprint
 * and jump impulses, integrates gravity and drag, then compares the observed packet position
 * against collision-resolved candidate paths. World collision is supplied by the Paper adapter.
 *
 * This deliberately covers ordinary land movement only. Fluids, vehicles, elytra, climbing,
 * riptide, levitation and other special movement modes are filtered by the caller.
 */
public final class MovementEngine {
    private static final long CLIENT_TICK_NANOS = 50_000_000L;
    private static final double INPUT_SCALE = 0.98;
    private static final double SPRINT_JUMP_BOOST = 0.2;
    private static final double AIR_SPRINT_ACCELERATION = 0.026;
    private static final double AIR_WALK_ACCELERATION = 0.02;
    private static final double GROUND_FRICTION_ACCELERATION = 0.21600002;

    private MovementEngine() {
    }

    /**
     * Compatibility entry point: returns the closest candidate from the complete bounded
     * per-tick branch search.
     */
    public static Verdict evaluate(Position previous, Position observed, MotionState previousMotion,
                                   long elapsedNanos, Input input, Context context, Settings settings,
                                   CollisionResolver collisionResolver) {
        List<Verdict> verdicts = evaluateAll(previous, observed, previousMotion, elapsedNanos,
                input, context, settings, collisionResolver);
        return verdicts.isEmpty() ? Verdict.invalid("no movement prediction candidates") : verdicts.get(0);
    }

    /**
     * Evaluates a bounded beam of legal input sequences. Unlike the single-result evaluator,
     * this branches again on every reconstructed client tick, so (for example) forward-then-stop
     * is distinct from forward-for-two-ticks. All endpoint-compatible states are returned.
     *
     * The per-starting-hypothesis beam cap prevents multi-tick packet gaps from causing
     * exponential work. Candidate states are ranked against the observed path's interpolated
     * endpoint, and equivalent position/velocity states are deduplicated.
     */
    public static List<Verdict> evaluateAll(Position previous, Position observed,
                                            MotionState previousMotion, long elapsedNanos,
                                            Input input, Context context, Settings settings,
                                            CollisionResolver collisionResolver) {
        if (previous == null || observed == null || previousMotion == null || context == null
                || settings == null) {
            return List.of(Verdict.invalid("missing movement state"));
        }
        if (!previous.isFinite() || !observed.isFinite()) {
            return List.of(Verdict.invalid("non-finite coordinates"));
        }
        if (!previousMotion.isFinite()) {
            return List.of(Verdict.invalid("non-finite predicted velocity"));
        }
        if (!context.isFinite()) {
            return List.of(Verdict.invalid("non-finite movement context"));
        }
        if (context.exempt()) {
            return List.of(Verdict.accept("movement state exempt", previousMotion, 0.0, 0.0));
        }

        long cappedNanos = Math.min(Math.max(0L, elapsedNanos),
                (long) (settings.maxPacketGapSeconds() * 1_000_000_000.0));
        int ticks = (int) Math.round(cappedNanos / (double) CLIENT_TICK_NANOS);
        ticks = Math.max(1, Math.min(settings.maxPredictionTicks(), ticks));

        double timingErrorTicks = Math.abs(cappedNanos - ticks * (double) CLIENT_TICK_NANOS)
                / CLIENT_TICK_NANOS;
        double tolerance = settings.positionTolerance()
                + Math.min(0.08, timingErrorTicks * 0.025)
                + Math.min(0.06, Math.max(0, ticks - 1) * 0.01);

        List<Branch> branches = new ArrayList<>();
        branches.add(new Branch(previous, previousMotion));
        for (int tick = 0; tick < ticks; tick++) {
            List<Branch> expanded = new ArrayList<>();
            for (Branch branch : branches) {
                for (CandidateInput candidate : candidateInputs(input, context, branch.motion())) {
                    Prediction prediction = simulateTick(branch.position(), branch.motion(), candidate,
                            context, settings, collisionResolver);
                    if (prediction.motion().isFinite() && prediction.position().isFinite()) {
                        addBranch(expanded, new Branch(prediction.position(), prediction.motion()));
                    }
                }
            }

            if (expanded.isEmpty()) {
                return List.of(Verdict.invalid("no valid movement prediction candidates"));
            }
            if (expanded.size() > MAX_BRANCHES_PER_HYPOTHESIS) {
                double progress = (tick + 1.0) / ticks;
                Position expected = new Position(
                        previous.x() + (observed.x() - previous.x()) * progress,
                        previous.y() + (observed.y() - previous.y()) * progress,
                        previous.z() + (observed.z() - previous.z()) * progress);
                expanded.sort((left, right) -> Double.compare(
                        left.position().distanceSquared(expected),
                        right.position().distanceSquared(expected)));
                expanded = new ArrayList<>(expanded.subList(0, MAX_BRANCHES_PER_HYPOTHESIS));
            }
            branches = expanded;
        }

        List<Verdict> accepted = new ArrayList<>();
        Verdict bestRejected = null;
        for (Branch branch : branches) {
            double offsetSquared = branch.position().distanceSquared(observed);
            double offset = Math.sqrt(offsetSquared);
            if (offset <= tolerance) {
                accepted.add(new Verdict(false, "predicted movement", offset, tolerance,
                        cappedNanos / 1_000_000_000.0, branch.motion()));
            } else {
                double errorX = Math.abs(observed.x() - branch.position().x());
                double errorY = Math.abs(observed.y() - branch.position().y());
                double errorZ = Math.abs(observed.z() - branch.position().z());
                String check = errorY > Math.max(errorX, errorZ) ? "vertical"
                        : errorX >= errorZ ? "horizontal-x" : "horizontal-z";
                Verdict rejected = new Verdict(true, check, offset, tolerance,
                        cappedNanos / 1_000_000_000.0, branch.motion());
                if (bestRejected == null || rejected.observed() < bestRejected.observed()) {
                    bestRejected = rejected;
                }
            }
        }

        if (!accepted.isEmpty()) {
            accepted.sort((left, right) -> Double.compare(left.observed(), right.observed()));
            return List.copyOf(accepted);
        }
        return List.of(bestRejected == null
                ? Verdict.invalid("no valid movement prediction candidates") : bestRejected);
    }

    private static List<CandidateInput> candidateInputs(Input input, Context context,
                                                          MotionState motion) {
        List<CandidateInput> candidates = new ArrayList<>(72);
        boolean[] sprintOptions = stateAlternatives(context.sprinting(), input, true);
        boolean[] sneakOptions = stateAlternatives(context.sneaking(), input, false);

        // Input, sprint and sneak observations are separate protocol events. Their latest values
        // are hints; enumerate both server-observed and packet-observed states when they disagree.
        // Direction and jump are re-selected independently on every reconstructed client tick.
        for (boolean sprinting : sprintOptions) {
            for (boolean sneaking : sneakOptions) {
                for (int sideways = -1; sideways <= 1; sideways++) {
                    for (int forward = -1; forward <= 1; forward++) {
                        if (sprinting && forward < 0) {
                            continue;
                        }
                        addCandidate(candidates, new CandidateInput(sideways, forward, false,
                                sprinting, sneaking));
                        if (motion.onGround()) {
                            addCandidate(candidates, new CandidateInput(sideways, forward, true,
                                    sprinting, sneaking));
                        }
                    }
                }
            }
        }
        return candidates;
    }

    private static boolean[] stateAlternatives(boolean current, Input input, boolean sprint) {
        if (input == null || !input.known()) {
            return new boolean[]{current};
        }
        boolean packetValue = sprint ? input.sprint() : input.sneak();
        return current == packetValue
                ? new boolean[]{current}
                : new boolean[]{current, packetValue};
    }

    private static void addCandidate(List<CandidateInput> candidates, CandidateInput candidate) {
        if (!candidates.contains(candidate)) {
            candidates.add(candidate);
        }
    }

    private static void addBranch(List<Branch> branches, Branch candidate) {
        for (Branch branch : branches) {
            if (Math.abs(branch.position().x() - candidate.position().x()) < 1.0e-4
                    && Math.abs(branch.position().y() - candidate.position().y()) < 1.0e-4
                    && Math.abs(branch.position().z() - candidate.position().z()) < 1.0e-4
                    && Math.abs(branch.motion().velocityX() - candidate.motion().velocityX()) < 1.0e-4
                    && Math.abs(branch.motion().velocityY() - candidate.motion().velocityY()) < 1.0e-4
                    && Math.abs(branch.motion().velocityZ() - candidate.motion().velocityZ()) < 1.0e-4
                    && branch.motion().onGround() == candidate.motion().onGround()) {
                return;
            }
        }
        branches.add(candidate);
    }

    private static Prediction simulateTick(Position position, MotionState initialMotion,
                                           CandidateInput input, Context context, Settings settings,
                                           CollisionResolver resolver) {
        double velocityX = initialMotion.velocityX();
        double velocityY = initialMotion.velocityY();
        double velocityZ = initialMotion.velocityZ();
        boolean onGround = initialMotion.onGround();

        boolean jumped = input.jump() && onGround;
        if (jumped) {
            double jumpVelocity = context.jumpStrength();
            if (context.jumpBoostAmplifier() >= 0) {
                jumpVelocity += 0.1 * (Math.min(10, context.jumpBoostAmplifier()) + 1);
            }
            velocityY = Math.max(jumpVelocity, velocityY);
            if (input.sprinting()) {
                double radians = Math.toRadians(context.yaw());
                velocityX += -Math.sin(radians) * SPRINT_JUMP_BOOST;
                velocityZ += Math.cos(radians) * SPRINT_JUMP_BOOST;
            }
            onGround = false;
        }

        double speedEffect = context.speedAmplifier() < 0 ? 1.0
                : 1.0 + 0.20 * (Math.min(10, context.speedAmplifier()) + 1);
        double acceleration;
        if (onGround) {
            double friction = Math.max(0.05, context.groundFriction());
            acceleration = context.movementSpeed() * speedEffect
                    * (input.sprinting() ? 1.3 : 1.0)
                    * (GROUND_FRICTION_ACCELERATION / (friction * friction * friction));
        } else {
            acceleration = (input.sprinting() ? AIR_SPRINT_ACCELERATION : AIR_WALK_ACCELERATION)
                    * speedEffect;
        }

        double[] localInput = transformInput(input.sideways(), input.forward(),
                input.sneaking() ? context.sneakingSpeedMultiplier() : 1.0);
        double radians = Math.toRadians(context.yaw());
        double sin = Math.sin(radians);
        double cos = Math.cos(radians);
        double accelerationX = (localInput[0] * cos - localInput[1] * sin) * acceleration;
        double accelerationZ = (localInput[1] * cos + localInput[0] * sin) * acceleration;
        velocityX += accelerationX;
        velocityZ += accelerationZ;

        Motion desired = new Motion(velocityX, onGround && !jumped ? 0.0 : velocityY, velocityZ);
        CollisionResult collision = resolver == null
                ? CollisionResult.unobstructed(desired, onGround && desired.y() <= 0.0)
                : resolver.resolve(position, desired, onGround, settings.stepHeight());
        if (collision == null || collision.movement() == null || !collision.movement().isFinite()) {
            return new Prediction(position, MotionState.invalid());
        }

        Motion moved = collision.movement();
        Position nextPosition = new Position(position.x() + moved.x(), position.y() + moved.y(),
                position.z() + moved.z());
        if (!nextPosition.isFinite()) {
            return new Prediction(nextPosition, MotionState.invalid());
        }

        if (collision.xCollided()) {
            velocityX = 0.0;
        }
        if (collision.zCollided()) {
            velocityZ = 0.0;
        }
        onGround = collision.onGround();
        if (collision.yCollided() || onGround) {
            velocityY = 0.0;
        } else if (context.hasGravity()) {
            velocityY = (velocityY - context.gravity()) * context.airDrag();
        } else {
            velocityY *= context.airDrag();
        }

        double horizontalDrag = onGround ? context.groundFriction() * 0.91 : 0.91;
        velocityX *= horizontalDrag;
        velocityZ *= horizontalDrag;
        velocityX *= context.blockSpeedFactor();
        velocityZ *= context.blockSpeedFactor();
        MotionState nextMotion = new MotionState(velocityX, velocityY, velocityZ, onGround);
        return new Prediction(nextPosition, nextMotion);
    }

    /**
     * Minecraft 1.21.5+ input shaping used by 1.21.11: normalized directional input is scaled,
     * then projected to the unit-square limit.
     */
    private static double[] transformInput(double sideways, double forward, double sneakMultiplier) {
        double length = Math.hypot(sideways, forward);
        if (length == 0.0) {
            return new double[]{0.0, 0.0};
        }

        double normalizedSideways = sideways / length;
        double normalizedForward = forward / length;
        double minorAxis = Math.min(Math.abs(normalizedSideways), Math.abs(normalizedForward));
        double majorAxis = Math.max(Math.abs(normalizedSideways), Math.abs(normalizedForward));
        double squareDistance = Math.sqrt(1.0 + square(minorAxis / majorAxis));
        double scaledLength = Math.min(INPUT_SCALE * squareDistance, 1.0);
        return new double[]{normalizedSideways * scaledLength * sneakMultiplier,
                normalizedForward * scaledLength * sneakMultiplier};
    }

    private static double square(double value) {
        return value * value;
    }

    public record Position(double x, double y, double z) {
        public boolean isFinite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }

        public double distanceSquared(Position other) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    public record Motion(double x, double y, double z) {
        public boolean isFinite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    public record MotionState(double velocityX, double velocityY, double velocityZ, boolean onGround) {
        public static MotionState initial() {
            return new MotionState(0.0, 0.0, 0.0, true);
        }

        static MotionState invalid() {
            return new MotionState(Double.NaN, Double.NaN, Double.NaN, false);
        }

        public boolean isFinite() {
            return Double.isFinite(velocityX) && Double.isFinite(velocityY)
                    && Double.isFinite(velocityZ);
        }
    }

    public record Input(boolean forward, boolean backward, boolean left, boolean right,
                        boolean jump, boolean sneak, boolean sprint, boolean known) {
        public static Input unknown() {
            return new Input(false, false, false, false, false, false, false, false);
        }
    }

    public record Context(boolean exempt, double movementSpeed, double gravity, double jumpStrength,
                          double groundFriction, double airDrag, double sneakingSpeedMultiplier,
                          double blockSpeedFactor, int speedAmplifier, int jumpBoostAmplifier,
                          double yaw, boolean sprinting, boolean sneaking, boolean hasGravity) {
        boolean isFinite() {
            return Double.isFinite(movementSpeed) && Double.isFinite(gravity)
                    && Double.isFinite(jumpStrength) && Double.isFinite(groundFriction)
                    && Double.isFinite(airDrag) && Double.isFinite(sneakingSpeedMultiplier)
                    && Double.isFinite(blockSpeedFactor) && Double.isFinite(yaw)
                    && movementSpeed >= 0.0 && gravity >= 0.0 && jumpStrength >= 0.0
                    && groundFriction > 0.0 && airDrag >= 0.0
                    && sneakingSpeedMultiplier >= 0.0 && blockSpeedFactor >= 0.0;
        }
    }

    public record Settings(double positionTolerance, double maxPacketGapSeconds,
                           int maxPredictionTicks, double stepHeight) {
        public Settings {
            if (!Double.isFinite(positionTolerance) || !Double.isFinite(maxPacketGapSeconds)
                    || !Double.isFinite(stepHeight) || positionTolerance < 0.0
                    || !(maxPacketGapSeconds > 0.0) || maxPredictionTicks < 1
                    || !(stepHeight >= 0.0)) {
                throw new IllegalArgumentException("Invalid movement predictor settings");
            }
        }
    }

    public record CollisionResult(Motion movement, boolean xCollided, boolean yCollided,
                                  boolean zCollided, boolean onGround) {
        public static CollisionResult unobstructed(Motion movement, boolean onGround) {
            return new CollisionResult(movement, false, false, false, onGround);
        }
    }

    @FunctionalInterface
    public interface CollisionResolver {
        CollisionResult resolve(Position position, Motion desired, boolean onGround, double stepHeight);
    }

    public record Verdict(boolean suspicious, String check, double observed, double allowed,
                          double elapsedSeconds, MotionState nextMotion) {
        static Verdict accept(String reason, MotionState nextMotion, double observed, double allowed) {
            return new Verdict(false, reason, observed, allowed, 0.0, nextMotion);
        }

        static Verdict accept(String reason, MotionState nextMotion, double observed,
                              double allowed, double elapsedSeconds) {
            return new Verdict(false, reason, observed, allowed, elapsedSeconds, nextMotion);
        }

        static Verdict invalid(String reason) {
            return new Verdict(true, reason, Double.POSITIVE_INFINITY, 0.0, 0.0, MotionState.invalid());
        }
    }

    private static final int MAX_BRANCHES_PER_HYPOTHESIS = 64;

    private record CandidateInput(double sideways, double forward, boolean jump,
                                  boolean sprinting, boolean sneaking) {
    }

    private record Branch(Position position, MotionState motion) {
    }

    private record Prediction(Position position, MotionState motion) {
    }
}
