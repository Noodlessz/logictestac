package dev.logicguard.packet;

/** Accessed from PacketEvents' network threads; all mutation is synchronized on this instance. */
public final class PacketInvariantState {
    private int selectedSlot;
    private boolean slotKnown;
    private boolean sprinting;
    private boolean sprintKnown;
    private boolean sneaking;
    private boolean sneakKnown;

    public PacketInvariantState(int selectedSlot, boolean sprinting, boolean sneaking) {
        this.selectedSlot = selectedSlot;
        this.slotKnown = selectedSlot >= 0 && selectedSlot <= 8;
        this.sprinting = sprinting;
        this.sprintKnown = true;
        this.sneaking = sneaking;
        this.sneakKnown = true;
    }

    /** Used only when a packet arrives before the Bukkit join callback has seeded state. */
    public PacketInvariantState() {
        this.selectedSlot = -1;
    }

    public synchronized boolean acceptHeldSlot(int slot) {
        if (slot < 0 || slot > 8) return false;
        if (!slotKnown) {
            selectedSlot = slot;
            slotKnown = true;
            return true;
        }
        if (slot == selectedSlot) return false;
        selectedSlot = slot;
        return true;
    }

    public synchronized void setSelectedSlot(int slot) {
        if (slot >= 0 && slot <= 8) {
            selectedSlot = slot;
            slotKnown = true;
        }
    }

    /** Returns false for a redundant state transition. */
    public synchronized boolean acceptAction(String action) {
        return switch (action) {
            case "START_SPRINTING" -> {
                if (sprintKnown && sprinting) yield false;
                sprinting = true;
                sprintKnown = true;
                yield true;
            }
            case "STOP_SPRINTING" -> {
                if (sprintKnown && !sprinting) yield false;
                sprinting = false;
                sprintKnown = true;
                yield true;
            }
            case "START_SNEAKING" -> {
                if (sneakKnown && sneaking) yield false;
                sneaking = true;
                sneakKnown = true;
                yield true;
            }
            case "STOP_SNEAKING" -> {
                if (sneakKnown && !sneaking) yield false;
                sneaking = false;
                sneakKnown = true;
                yield true;
            }
            default -> true;
        };
    }

    public synchronized void setSprinting(boolean value) {
        sprinting = value;
        sprintKnown = true;
    }
    public synchronized void setSneaking(boolean value) {
        sneaking = value;
        sneakKnown = true;
    }
}
