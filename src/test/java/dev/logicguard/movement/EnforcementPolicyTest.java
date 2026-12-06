package dev.logicguard.movement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EnforcementPolicyTest {
    @Test
    void missingOrInvalidModeFailsClosedToObserveOnly() {
        assertFalse(EnforcementPolicy.setbacksEnabled(null, true));
        assertFalse(EnforcementPolicy.setbacksEnabled("", true));
        assertFalse(EnforcementPolicy.setbacksEnabled("automatic", true));
        assertFalse(EnforcementPolicy.setbacksEnabled("observe", true));
    }

    @Test
    void setbackRequiresBothExplicitSwitches() {
        assertFalse(EnforcementPolicy.setbacksEnabled("setback", false));
        assertFalse(EnforcementPolicy.setbacksEnabled("observe", true));
        assertTrue(EnforcementPolicy.setbacksEnabled("setback", true));
    }

    @Test
    void modeMatchingIsCaseInsensitiveAndWhitespaceTolerant() {
        assertTrue(EnforcementPolicy.setbacksEnabled(" SETBACK ", true));
    }
}
