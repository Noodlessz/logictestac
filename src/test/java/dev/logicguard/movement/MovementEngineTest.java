package dev.logicguard.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class MovementEngineTest {
    private static final MovementEngine.Settings SETTINGS =
            new MovementEngine.Settings(0.12, 0.75, 15, 0.6);
    private static final MovementEngine.Context NORMAL =
            new MovementEngine.Context(false, 0.1, 0.08, 0.42, 0.6, 0.91,
                    0.3, 1.0, -1, -1, 0, false, false, true);

    private MovementEngine.Verdict evaluate(MovementEngine.Position from,
                                            MovementEngine.Position to,
                                            MovementEngine.MotionState motion,
                                            MovementEngine.Input input,
                                            MovementEngine.Context context,
                                            long elapsed) {
        return MovementEngine.evaluate(from, to, motion, elapsed, input, context,
                SETTINGS, null);
    }

    @Test
    void normalWalkingUsesTickAccelerationAndCarriesVelocity() {
        var input = new MovementEngine.Input(true, false, false, false,
                false, false, false, true);
        var first = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.098), MovementEngine.MotionState.initial(),
                input, NORMAL, 50_000_000L);
        assertFalse(first.suspicious());
        assertTrue(first.nextMotion().velocityZ() > 0.0);
    }

    @Test
    void sprintingUsesSprintAttributeAndForwardOnlyInput() {
        var sprint = new MovementEngine.Input(true, false, false, false,
                false, false, true, true);
        var sprintContext = new MovementEngine.Context(false, 0.1, 0.08, 0.42, 0.6, 0.91,
                0.3, 1.0, -1, -1, 0, true, false, true);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.1274), MovementEngine.MotionState.initial(),
                sprint, sprintContext, 50_000_000L);
        assertFalse(result.suspicious());
    }

    @Test
    void groundedJumpAppliesJumpStrengthAndGravity() {
        var jump = new MovementEngine.Input(false, false, false, false,
                true, false, false, true);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64.42, 0), MovementEngine.MotionState.initial(),
                jump, NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
        assertTrue(result.nextMotion().velocityY() > 0.0);
    }

    @Test
    void jumpIsStillPredictedWhenMovementPacketArrivesBeforeJumpInputPacket() {
        var staleInput = new MovementEngine.Input(false, false, false, false,
                false, false, false, true);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64.333, 0), MovementEngine.MotionState.initial(),
                staleInput, NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
    }

    @Test
    void movementDirectionIsNotRejectedWhenInputPacketOrderDiffers() {
        var staleInput = new MovementEngine.Input(false, false, false, false,
                false, false, false, true);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.098), MovementEngine.MotionState.initial(),
                staleInput, NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
    }

    @Test
    void diagonalInputIsNormalizedAndDoesNotExceedCardinalInput() {
        var diagonal = new MovementEngine.Input(true, false, true, false,
                false, false, false, true);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.069, 64, 0.069), MovementEngine.MotionState.initial(),
                diagonal, NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
        assertEquals(Math.abs(result.nextMotion().velocityX()),
                Math.abs(result.nextMotion().velocityZ()), 0.0001);
    }

    @Test
    void knockbackImpulseIsUsedAsStartingVelocityRatherThanExtraSpeedAllowance() {
        var knocked = new MovementEngine.MotionState(0.42, 0.0, 0.0, false);
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0.382, 64, 0), knocked,
                MovementEngine.Input.unknown(), NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
    }

    @Test
    void collisionResolverClipsMovementAgainstWall() {
        MovementEngine.CollisionResolver wall = (position, desired, onGround, stepHeight) ->
                new MovementEngine.CollisionResult(
                        new MovementEngine.Motion(0.0, desired.y(), desired.z()),
                        desired.x() != 0.0, false, false, onGround);
        var input = new MovementEngine.Input(true, false, false, false,
                false, false, false, true);
        var result = MovementEngine.evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0), MovementEngine.MotionState.initial(),
                50_000_000L, input, NORMAL, SETTINGS, wall);
        assertFalse(result.suspicious());
        assertEquals(0.0, result.nextMotion().velocityX(), 1.0e-9);
    }

    @Test
    void inputMayChangeBetweenReconstructedTicks() {
        var strictSettings = new MovementEngine.Settings(0.003, 0.75, 15, 0.0);
        var result = MovementEngine.evaluateAll(
                new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.151508),
                MovementEngine.MotionState.initial(), 100_000_000L,
                MovementEngine.Input.unknown(), NORMAL, strictSettings, null);

        assertTrue(result.stream().anyMatch(verdict -> !verdict.suspicious()
                && verdict.nextMotion().velocityZ() > 0.02
                && verdict.nextMotion().velocityZ() < 0.04),
                "forward on one tick followed by neutral input on the next must survive");
    }

    @Test
    void evaluateReturnsTheBestResultFromTheBranchSet() {
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0.098),
                MovementEngine.MotionState.initial(), MovementEngine.Input.unknown(),
                NORMAL, 50_000_000L);
        assertFalse(result.suspicious());
        assertEquals("predicted movement", result.check());
    }

    @Test
    void packetTimingIsCappedAndToleranceDoesNotGrowWithoutBound() {
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(20, 64, 0), MovementEngine.MotionState.initial(),
                MovementEngine.Input.unknown(), NORMAL, 10_000_000_000L);
        assertTrue(result.suspicious());
        assertEquals(0.75, result.elapsedSeconds(), 0.0001);
        assertTrue(result.allowed() < 0.3);
    }

    @Test
    void nonFiniteAndInvalidStateIsRejected() {
        var result = evaluate(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(Double.NaN, 64, 0), MovementEngine.MotionState.initial(),
                MovementEngine.Input.unknown(), NORMAL, 50_000_000L);
        assertTrue(result.suspicious());
        assertEquals("non-finite coordinates", result.check());
    }
}
