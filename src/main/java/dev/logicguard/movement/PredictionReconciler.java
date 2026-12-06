package dev.logicguard.movement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * Bounded set-based prediction reconciliation.
 *
 * Each hypothesis is a distinct possible client velocity at the same last accepted packet
 * position. A hypothesis survives only when the ordinary movement simulator can explain the
 * newly observed position within its configured tolerance. Invalid paths are discarded, not
 * averaged into a fabricated velocity.
 */
public final class PredictionReconciler {
    public static final int DEFAULT_MAX_HYPOTHESES = 32;

    private final int maximumHypotheses;
    private List<MovementEngine.MotionState> hypotheses = new ArrayList<>(
            List.of(MovementEngine.MotionState.initial()));

    public PredictionReconciler() {
        this(DEFAULT_MAX_HYPOTHESES);
    }

    public PredictionReconciler(int maximumHypotheses) {
        if (maximumHypotheses < 1 || maximumHypotheses > 256) {
            throw new IllegalArgumentException("maximumHypotheses must be between 1 and 256");
        }
        this.maximumHypotheses = maximumHypotheses;
    }

    public synchronized void reset(MovementEngine.MotionState state) {
        hypotheses = new ArrayList<>(List.of(requireFinite(state)));
    }

    /** Adds a separately justified state, for example a packet-order alternative. */
    public synchronized void addHypothesis(MovementEngine.MotionState state) {
        MovementEngine.MotionState candidate = requireFinite(state);
        if (!containsEquivalent(hypotheses, candidate)) {
            hypotheses.add(candidate);
            trim();
        }
    }

    public synchronized List<MovementEngine.MotionState> hypotheses() {
        return List.copyOf(hypotheses);
    }

    /**
     * Evaluates every surviving state. All states that explain the packet are retained for the
     * next packet; if none explain it, the best failed verdict is returned and the prior set is
     * left intact so one bad/out-of-order packet cannot erase all history.
     */
    public synchronized MovementEngine.Verdict reconcile(
            MovementEngine.Position previous,
            MovementEngine.Position observed,
            long elapsedNanos,
            MovementEngine.Input input,
            MovementEngine.Context context,
            MovementEngine.Settings settings,
            MovementEngine.CollisionResolver collisionResolver,
            Function<MovementEngine.MotionState, MovementEngine.Verdict> evaluator) {

        if (hypotheses.isEmpty()) {
            hypotheses.add(MovementEngine.MotionState.initial());
        }
        List<MovementEngine.MotionState> survivors = new ArrayList<>();
        MovementEngine.Verdict bestAccepted = null;
        MovementEngine.Verdict bestRejected = null;

        for (MovementEngine.MotionState state : hypotheses) {
            MovementEngine.Verdict verdict = evaluator.apply(state);
            if (verdict == null) continue;
            if (!verdict.suspicious()) {
                if (!containsEquivalent(survivors, verdict.nextMotion())) {
                    survivors.add(verdict.nextMotion());
                }
                if (bestAccepted == null || verdict.observed() < bestAccepted.observed()) {
                    bestAccepted = verdict;
                }
            } else if (bestRejected == null || verdict.observed() < bestRejected.observed()) {
                bestRejected = verdict;
            }
        }

        if (!survivors.isEmpty()) {
            hypotheses = survivors;
            trim();
            return bestAccepted;
        }
        return bestRejected == null
                ? MovementEngine.Verdict.invalid("no prediction hypotheses available")
                : bestRejected;
    }

    /**
     * Reconciles every accepted branch returned for each previous motion hypothesis. The
     * closest compatible branches are retained, up to the configured global hypothesis bound.
     */
    public synchronized MovementEngine.Verdict reconcileAll(
            MovementEngine.Position previous,
            MovementEngine.Position observed,
            long elapsedNanos,
            MovementEngine.Input input,
            MovementEngine.Context context,
            MovementEngine.Settings settings,
            MovementEngine.CollisionResolver collisionResolver,
            Function<MovementEngine.MotionState, List<MovementEngine.Verdict>> evaluator) {

        if (hypotheses.isEmpty()) {
            hypotheses.add(MovementEngine.MotionState.initial());
        }
        List<MovementEngine.Verdict> accepted = new ArrayList<>();
        MovementEngine.Verdict bestRejected = null;

        for (MovementEngine.MotionState state : hypotheses) {
            List<MovementEngine.Verdict> verdicts = evaluator.apply(state);
            if (verdicts == null) {
                continue;
            }
            for (MovementEngine.Verdict verdict : verdicts) {
                if (verdict == null) {
                    continue;
                }
                MovementEngine.MotionState next = verdict.nextMotion();
                if (!verdict.suspicious() && next != null && next.isFinite()) {
                    accepted.add(verdict);
                } else if (bestRejected == null || verdict.observed() < bestRejected.observed()) {
                    bestRejected = verdict;
                }
            }
        }

        if (accepted.isEmpty()) {
            return bestRejected == null
                    ? MovementEngine.Verdict.invalid("no prediction hypotheses available")
                    : bestRejected;
        }

        accepted.sort(Comparator.comparingDouble(MovementEngine.Verdict::observed));
        List<MovementEngine.MotionState> survivors = new ArrayList<>(maximumHypotheses);
        for (MovementEngine.Verdict verdict : accepted) {
            MovementEngine.MotionState next = verdict.nextMotion();
            if (!containsEquivalent(survivors, next)) {
                survivors.add(next);
                if (survivors.size() >= maximumHypotheses) {
                    break;
                }
            }
        }
        hypotheses = survivors;
        return accepted.get(0);
    }

    private void trim() {
        if (hypotheses.size() <= maximumHypotheses) return;
        hypotheses.sort(Comparator.comparingDouble(s -> horizontalSpeedSquared(s)
                + s.velocityY() * s.velocityY()));
        hypotheses = new ArrayList<>(hypotheses.subList(0, maximumHypotheses));
    }

    private static double horizontalSpeedSquared(MovementEngine.MotionState state) {
        return state.velocityX() * state.velocityX() + state.velocityZ() * state.velocityZ();
    }

    private static boolean containsEquivalent(List<MovementEngine.MotionState> states,
                                               MovementEngine.MotionState candidate) {
        if (candidate == null || !candidate.isFinite()) return false;
        for (MovementEngine.MotionState state : states) {
            if (Math.abs(state.velocityX() - candidate.velocityX()) < 1.0e-4
                    && Math.abs(state.velocityY() - candidate.velocityY()) < 1.0e-4
                    && Math.abs(state.velocityZ() - candidate.velocityZ()) < 1.0e-4
                    && state.onGround() == candidate.onGround()) return true;
        }
        return false;
    }

    private static MovementEngine.MotionState requireFinite(MovementEngine.MotionState state) {
        if (state == null || !state.isFinite()) {
            throw new IllegalArgumentException("Prediction hypothesis must have finite velocity");
        }
        return state;
    }
}
