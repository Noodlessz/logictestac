package dev.logicguard.movement;

import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PredictionReconcilerTest {
    @Test
    void keepsDistinctValidHypothesesAndDeduplicatesEquivalentStates() {
        PredictionReconciler reconciler = new PredictionReconciler(8);
        var first = new MovementEngine.MotionState(0.1, 0, 0, true);
        var second = new MovementEngine.MotionState(0.2, 0, 0, true);
        reconciler.reset(first);
        reconciler.addHypothesis(second);
        reconciler.addHypothesis(new MovementEngine.MotionState(0.10001, 0, 0, true));
        assertEquals(2, reconciler.hypotheses().size());
    }

    @Test
    void reconcileAllRetainsMultipleInputBranchesFromOneStartingHypothesis() {
        PredictionReconciler reconciler = new PredictionReconciler(8);
        reconciler.reset(MovementEngine.MotionState.initial());
        var first = new MovementEngine.MotionState(0.1, 0.0, 0.0, true);
        var second = new MovementEngine.MotionState(0.0, 0.1, 0.0, false);

        var result = reconciler.reconcileAll(
                new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0),
                50_000_000L, MovementEngine.Input.unknown(),
                new MovementEngine.Context(false, 0.1, 0.08, 0.42, 0.6, 0.91,
                        0.3, 1, -1, -1, 0, false, false, true),
                new MovementEngine.Settings(0.1, 0.75, 15, 0.6), null,
                state -> List.of(
                        new MovementEngine.Verdict(false, "branch-a", 0.01, 0.1, 0.05, first),
                        new MovementEngine.Verdict(false, "branch-b", 0.02, 0.1, 0.05, second)));

        assertFalse(result.suspicious());
        assertEquals(2, reconciler.hypotheses().size());
        assertTrue(reconciler.hypotheses().contains(first));
        assertTrue(reconciler.hypotheses().contains(second));
    }

    @Test
    void rejectsNonFiniteHypotheses() {
        PredictionReconciler reconciler = new PredictionReconciler();
        assertThrows(IllegalArgumentException.class,
                () -> reconciler.addHypothesis(new MovementEngine.MotionState(Double.NaN, 0, 0, true)));
    }

    @Test
    void boundsHypothesisGrowth() {
        PredictionReconciler reconciler = new PredictionReconciler(3);
        reconciler.reset(new MovementEngine.MotionState(0, 0, 0, true));
        for (int i = 1; i < 10; i++) {
            reconciler.addHypothesis(new MovementEngine.MotionState(i * 0.1, 0, 0, true));
        }
        assertEquals(3, reconciler.hypotheses().size());
    }

    @Test
    void successfulReconciliationReplacesSetWithOnlySurvivingStates() {
        PredictionReconciler reconciler = new PredictionReconciler();
        reconciler.reset(new MovementEngine.MotionState(0, 0, 0, true));
        reconciler.addHypothesis(new MovementEngine.MotionState(0.2, 0, 0, true));
        var accepted = new MovementEngine.MotionState(0.05, 0, 0, true);
        var result = reconciler.reconcile(new MovementEngine.Position(0, 64, 0),
                new MovementEngine.Position(0, 64, 0), 50_000_000L,
                MovementEngine.Input.unknown(),
                new MovementEngine.Context(false, 0.1, 0.08, 0.42, 0.6, 0.91,
                        0.3, 1, -1, -1, 0, false, false, true),
                new MovementEngine.Settings(0.1, 0.75, 15, 0.6), null,
                state -> state.velocityX() < 0.1
                        ? new MovementEngine.Verdict(false, "ok", 0, 0.1, 0.05, accepted)
                        : new MovementEngine.Verdict(true, "rejected", 1, 0.1, 0.05, state));
        assertFalse(result.suspicious());
        assertEquals(1, reconciler.hypotheses().size());
        assertEquals(accepted, reconciler.hypotheses().getFirst());
    }
}
