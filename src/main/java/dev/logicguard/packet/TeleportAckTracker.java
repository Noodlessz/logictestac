package dev.logicguard.packet;

import java.util.HashSet;
import java.util.Set;

/**
 * Tracks client acknowledgements for position-correction packets actually observed leaving the
 * server. Accessed from PacketEvents network threads, so all methods are synchronized.
 */
public final class TeleportAckTracker {
    private static final int MAX_PENDING = 128;
    private final Set<Integer> pendingIds = new HashSet<>();
    private boolean tracking;

    public synchronized void recordServerTeleport(int teleportId) {
        // If a server/plugin produces an implausibly large number of unacknowledged teleports,
        // pause enforcement until the known queue drains rather than evicting valid IDs.
        if (!tracking && pendingIds.isEmpty()) tracking = true;
        if (!tracking) return;
        if (pendingIds.contains(teleportId)) return;
        if (pendingIds.size() >= MAX_PENDING) {
            tracking = false;
            return;
        }
        pendingIds.add(teleportId);
    }

    public synchronized Confirmation confirm(int teleportId) {
        if (pendingIds.remove(teleportId)) return Confirmation.ACCEPTED;
        return tracking ? Confirmation.UNEXPECTED : Confirmation.UNTRACKED;
    }

    public synchronized int pendingCount() { return pendingIds.size(); }
    public synchronized boolean isTracking() { return tracking; }

    public enum Confirmation { ACCEPTED, UNEXPECTED, UNTRACKED }
}
