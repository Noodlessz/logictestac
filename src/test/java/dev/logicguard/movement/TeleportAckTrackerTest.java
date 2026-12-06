package dev.logicguard.movement;

import dev.logicguard.packet.TeleportAckTracker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TeleportAckTrackerTest {
    @Test
    void ignoresConfirmationsUntilAnOutboundTeleportHasBeenObserved() {
        TeleportAckTracker tracker = new TeleportAckTracker();
        assertEquals(TeleportAckTracker.Confirmation.UNTRACKED, tracker.confirm(7));
    }

    @Test
    void acceptsAValidAcknowledgementOnlyOnce() {
        TeleportAckTracker tracker = new TeleportAckTracker();
        tracker.recordServerTeleport(42);
        assertEquals(TeleportAckTracker.Confirmation.ACCEPTED, tracker.confirm(42));
        assertEquals(TeleportAckTracker.Confirmation.UNEXPECTED, tracker.confirm(42));
    }

    @Test
    void acceptsMultiplePendingTeleportsOutOfOrder() {
        TeleportAckTracker tracker = new TeleportAckTracker();
        tracker.recordServerTeleport(10);
        tracker.recordServerTeleport(11);
        assertEquals(TeleportAckTracker.Confirmation.ACCEPTED, tracker.confirm(11));
        assertEquals(TeleportAckTracker.Confirmation.ACCEPTED, tracker.confirm(10));
        assertEquals(0, tracker.pendingCount());
    }

    @Test
    void pausesRatherThanEvictingPendingIdsWhenQueueIsAbnormallyLarge() {
        TeleportAckTracker tracker = new TeleportAckTracker();
        for (int id = 0; id < 129; id++) tracker.recordServerTeleport(id);
        assertFalse(tracker.isTracking());
        assertEquals(128, tracker.pendingCount());
        for (int id = 0; id < 128; id++) {
            assertEquals(TeleportAckTracker.Confirmation.ACCEPTED, tracker.confirm(id));
        }
        assertEquals(TeleportAckTracker.Confirmation.UNTRACKED, tracker.confirm(128));
        tracker.recordServerTeleport(129);
        assertEquals(TeleportAckTracker.Confirmation.ACCEPTED, tracker.confirm(129));
    }
}
