package dev.logicguard.movement;

import java.util.Locale;

/**
 * Fail-closed policy for movement enforcement.
 *
 * The conservative walking predictor is not complete vanilla physics parity, so setbacks
 * require both an explicit mode selection and the legacy setback enable switch.
 */
public final class EnforcementPolicy {
    private EnforcementPolicy() {
    }

    public static boolean setbacksEnabled(String configuredMode, boolean setbackSwitchEnabled) {
        if (!setbackSwitchEnabled || configuredMode == null) {
            return false;
        }
        return "setback".equals(configuredMode.trim().toLowerCase(Locale.ROOT));
    }
}
