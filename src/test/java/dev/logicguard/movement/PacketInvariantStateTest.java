package dev.logicguard.movement;

import dev.logicguard.packet.PacketInvariantState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PacketInvariantStateTest {
    @Test
    void acceptsOnlyActualHotbarChanges() {
        PacketInvariantState state = new PacketInvariantState(2, false, false);
        assertFalse(state.acceptHeldSlot(2));
        assertTrue(state.acceptHeldSlot(3));
        assertFalse(state.acceptHeldSlot(3));
    }

    @Test
    void rejectsHotbarIndexesOutsideZeroThroughEight() {
        PacketInvariantState state = new PacketInvariantState(0, false, false);
        assertFalse(state.acceptHeldSlot(-1));
        assertFalse(state.acceptHeldSlot(9));
        assertTrue(state.acceptHeldSlot(8));
    }

    @Test
    void bukkitResynchronizationSeedsPreviouslyUnknownState() {
        PacketInvariantState state = new PacketInvariantState();
        state.setSelectedSlot(4);
        assertFalse(state.acceptHeldSlot(4));
        state.setSprinting(false);
        assertFalse(state.acceptAction("STOP_SPRINTING"));
        state.setSneaking(true);
        assertFalse(state.acceptAction("START_SNEAKING"));
    }

    @Test
    void firstObservedHotbarPacketSeedsUnknownState() {
        PacketInvariantState state = new PacketInvariantState();
        assertTrue(state.acceptHeldSlot(5));
        assertFalse(state.acceptHeldSlot(5));
    }

    @Test
    void firstObservedEntityActionSeedsUnknownState() {
        PacketInvariantState state = new PacketInvariantState();
        assertTrue(state.acceptAction("START_SPRINTING"));
        assertFalse(state.acceptAction("START_SPRINTING"));
    }

    @Test
    void detectsDuplicateSprintAndSneakTransitions() {
        PacketInvariantState state = new PacketInvariantState(0, false, false);
        assertTrue(state.acceptAction("START_SPRINTING"));
        assertFalse(state.acceptAction("START_SPRINTING"));
        assertTrue(state.acceptAction("STOP_SPRINTING"));
        assertFalse(state.acceptAction("STOP_SPRINTING"));
        assertTrue(state.acceptAction("START_SNEAKING"));
        assertFalse(state.acceptAction("START_SNEAKING"));
    }
}
