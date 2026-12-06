package dev.logicguard.movement;

/**
 * A conservative kinematic prediction envelope. This is intentionally not presented as a
 * byte-for-byte reproduction of the vanilla client collision solver.
 *
 * The check compares a reported movement step against a generous physical envelope, including
 * potion modifiers and server-applied velocity. Downward movement is not speed-capped because
 * legitimate free-fall can approach Minecraft's terminal velocity.
 */
public final class MovementEngine {
    private MovementEngine() { }

    public static Verdict evaluate(Position previous, Position current, long elapsedNanos,
                                   Context context, Settings settings) {
        if (previous == null || current == null || context == null || settings == null) {
            return Verdict.invalid("missing movement state");
        }
        if (!previous.isFinite() || !current.isFinite()) {
            return Verdict.invalid("non-finite coordinates");
        }
        if (context.exempt()) {
            return Verdict.accept("movement state exempt");
        }
        if (!Double.isFinite(context.velocityX()) || !Double.isFinite(context.velocityY())
                || !Double.isFinite(context.velocityZ())) {
            return Verdict.invalid("non-finite velocity state");
        }

        double rawSeconds = Math.max(0.0, elapsedNanos / 1_000_000_000.0);
        // Scale all allowances with actual packet time. A fixed per-packet buffer would
        // accidentally reward clients that send packets more frequently than 20 Hz.
        double seconds = Math.max(0.001, Math.min(settings.maxPacketGapSeconds(), rawSeconds));
        double tickCount = seconds * 20.0;

        double dx = current.x() - previous.x();
        double dy = current.y() - previous.y();
        double dz = current.z() - previous.z();
        double horizontalDistance = Math.hypot(dx, dz);

        int speedAmplifier = Math.min(10, Math.max(-1, context.speedAmplifier()));
        double speedMultiplier = speedAmplifier < 0 ? 1.0 : 1.0 + (0.20 * (speedAmplifier + 1));
        double horizontalLimit = settings.maxHorizontalSpeed() * speedMultiplier;
        double horizontalAllowance = horizontalLimit * seconds
                + settings.horizontalBuffer() * tickCount;
        // PlayerVelocityEvent values are per-tick velocity components. Compensate in the
        // impulse direction instead of adding a directionless scalar budget that could excuse
        // sideways movement during knockback.
        double impulseMagnitude = Math.hypot(context.velocityX(), context.velocityZ());
        double residualHorizontalDistance = horizontalDistance;
        if (impulseMagnitude > 1.0e-9) {
            double impulseUnitX = context.velocityX() / impulseMagnitude;
            double impulseUnitZ = context.velocityZ() / impulseMagnitude;
            double movementAlongImpulse = dx * impulseUnitX + dz * impulseUnitZ;
            double movementPerpendicular = -dx * impulseUnitZ + dz * impulseUnitX;
            double expectedImpulseDistance = impulseMagnitude * tickCount * settings.velocityMultiplier();
            // Only subtract a server impulse when the player's displacement actually follows it.
            // Being blocked by a wall or choosing not to move must not create a violation.
            double residualAlongImpulse = movementAlongImpulse > 0.0
                    ? Math.max(0.0, movementAlongImpulse - expectedImpulseDistance)
                    : movementAlongImpulse;
            residualHorizontalDistance = Math.hypot(residualAlongImpulse, movementPerpendicular);
        }

        if (residualHorizontalDistance > horizontalAllowance) {
            return new Verdict(true, "horizontal", residualHorizontalDistance, horizontalAllowance, seconds);
        }

        // Jump boost is modelled as extra upward headroom. The fixed buffer covers ordinary jump
        // impulses and small differences between server/client tick scheduling.
        int jumpAmplifier = Math.min(10, Math.max(-1, context.jumpAmplifier()));
        double jumpBoostAllowance = jumpAmplifier < 0 ? 0.0 : 1.5 * (jumpAmplifier + 1);
        double expectedImpulseY = context.velocityY() * tickCount * settings.velocityMultiplier();
        double residualVerticalMovement = dy;
        if (dy > 0.0) {
            residualVerticalMovement = expectedImpulseY > 0.0
                    ? Math.max(0.0, dy - expectedImpulseY)
                    : dy - expectedImpulseY;
        }
        double verticalAllowance = (settings.maxUpwardSpeed() + jumpBoostAllowance) * seconds
                + settings.verticalBuffer() * tickCount;

        if (residualVerticalMovement > verticalAllowance) {
            return new Verdict(true, "vertical-up", residualVerticalMovement, verticalAllowance, seconds);
        }

        return Verdict.accept("within movement envelope");
    }

    public record Position(double x, double y, double z) {
        public boolean isFinite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    public record Context(boolean exempt, int speedAmplifier, int jumpAmplifier,
                          double velocityX, double velocityY, double velocityZ) { }

    public record Settings(double maxHorizontalSpeed, double maxUpwardSpeed,
                           double horizontalBuffer, double verticalBuffer,
                           double velocityMultiplier, double maxPacketGapSeconds) {
        public Settings {
            if (!Double.isFinite(maxHorizontalSpeed) || !Double.isFinite(maxUpwardSpeed)
                    || !Double.isFinite(horizontalBuffer) || !Double.isFinite(verticalBuffer)
                    || !Double.isFinite(velocityMultiplier) || !Double.isFinite(maxPacketGapSeconds)
                    || !(maxHorizontalSpeed > 0) || !(maxUpwardSpeed > 0)
                    || horizontalBuffer < 0 || verticalBuffer < 0
                    || velocityMultiplier < 0 || !(maxPacketGapSeconds > 0)) {
                throw new IllegalArgumentException("Invalid movement engine settings");
            }
        }
    }

    public record Verdict(boolean suspicious, String check, double observed,
                          double allowed, double elapsedSeconds) {
        static Verdict accept(String reason) {
            return new Verdict(false, reason, 0, 0, 0);
        }
        static Verdict invalid(String reason) {
            return new Verdict(true, reason, Double.POSITIVE_INFINITY, 0, 0);
        }
    }
}
