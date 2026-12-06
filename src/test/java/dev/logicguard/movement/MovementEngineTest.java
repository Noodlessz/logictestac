package dev.logicguard.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovementEngineTest {
    private final MovementEngine.Settings settings = new MovementEngine.Settings(
            9.5, 12.0, 0.18, 0.10, 1.25, 0.75);
    private final MovementEngine.Context normal = new MovementEngine.Context(
            false, -1, -1, 0, 0, 0);

    @Test
    void normalSprintStepIsAccepted() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.29, 64, 0), 50_000_000L, normal, settings);
        assertFalse(result.suspicious());
    }

    @Test
    void extremeHorizontalStepIsRejected() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(3.0, 64, 0), 50_000_000L, normal, settings);
        assertTrue(result.suspicious());
        assertEquals("horizontal", result.check());
    }

    @Test
    void extremeUpwardStepIsRejected() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 67, 0), 50_000_000L, normal, settings);
        assertTrue(result.suspicious());
        assertEquals("vertical-up", result.check());
    }

    @Test
    void fastDownwardFallIsNotMistakenForFlyCheat() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 100, 0),
                new MovementEngine.Position(0, 90, 0), 100_000_000L, normal, settings);
        assertFalse(result.suspicious());
    }

    @Test
    void speedPotionIncreasesHorizontalAllowance() {
        var noPotion = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.72, 64, 0), 50_000_000L, normal, settings);
        var speedTwo = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.72, 64, 0), 50_000_000L,
                new MovementEngine.Context(false, 1, -1, 0, 0, 0), settings);
        assertTrue(noPotion.suspicious());
        assertFalse(speedTwo.suspicious());
    }

    @Test
    void exemptMovementDoesNotFlag() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(100, 100, 100), 50_000_000L,
                new MovementEngine.Context(true, -1, -1, 0, 0, 0), settings);
        assertFalse(result.suspicious());
    }

    @Test
    void toleranceScalesWithPacketIntervalRatherThanPacketCount() {
        var slowerPacketRate = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.65, 64, 0), 50_000_000L, normal, settings);
        var fasterPacketRate = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.13, 64, 0), 10_000_000L, normal, settings);
        assertFalse(slowerPacketRate.suspicious());
        assertFalse(fasterPacketRate.suspicious());

        var tooFastAt20Hz = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.70, 64, 0), 50_000_000L, normal, settings);
        var tooFastAt100Hz = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.14, 64, 0), 10_000_000L, normal, settings);
        assertTrue(tooFastAt20Hz.suspicious());
        assertTrue(tooFastAt100Hz.suspicious());
    }

    @Test
    void serverVelocityImpulseAddsTemporaryHorizontalAllowance() {
        var withoutImpulse = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.85, 64, 0), 50_000_000L, normal, settings);
        var withImpulse = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.85, 64, 0), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, 0.20, 0, 0), settings);
        assertTrue(withoutImpulse.suspicious());
        assertFalse(withImpulse.suspicious());
    }

    @Test
    void velocityImpulseDoesNotPenalizeAPlayerBlockedFromMoving() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, 0.80, 0.80, 0), settings);
        assertFalse(result.suspicious());
    }

    @Test
    void velocityImpulseDoesNotExcuseMovementAtRightAnglesToIt() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.85), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, 0.20, 0, 0), settings);
        assertTrue(result.suspicious());
        assertEquals("horizontal", result.check());
    }

    @Test
    void downwardImpulseDoesNotPenalizePlayerWhoDoesNotMoveUpward() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, 0, -0.80, 0), settings);
        assertFalse(result.suspicious());
    }

    @Test
    void upwardVelocityImpulseIsAccountedForInItsActualDirection() {
        var withoutImpulse = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64.85, 0), 50_000_000L, normal, settings);
        var withUpwardImpulse = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64.85, 0), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, 0, 0.20, 0), settings);
        assertTrue(withoutImpulse.suspicious());
        assertFalse(withUpwardImpulse.suspicious());
    }

    @Test
    void elapsedTimeIsCappedAfterLongPacketGap() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(20, 64, 0), 10_000_000_000L, normal, settings);
        assertTrue(result.suspicious());
        assertEquals(0.75, result.elapsedSeconds(), 0.0001);
    }

    @Test
    void invalidVelocityStateIsRejected() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.1, 64, 0), 50_000_000L,
                new MovementEngine.Context(false, -1, -1, Double.NaN, 0, 0), settings);
        assertTrue(result.suspicious());
        assertEquals("non-finite velocity state", result.check());
    }

    @Test
    void nonFiniteCoordinatesAreRejected() {
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(Double.NaN, 64, 0), 50_000_000L, normal, settings);
        assertTrue(result.suspicious());
    }
}
