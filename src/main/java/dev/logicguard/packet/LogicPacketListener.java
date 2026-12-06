package dev.logicguard.packet;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientEntityAction;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientHeldItemChange;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerInput;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPosition;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerPositionAndRotation;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientPlayerRotation;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTeleportConfirm;
import dev.logicguard.LogicGuard;
import dev.logicguard.movement.MovementEngine;

import java.util.UUID;

/**
 * PacketEvents callback. It only reads packet data and writes to concurrent state/queues here;
 * all Bukkit API access is deferred to the server thread.
 */
public final class LogicPacketListener extends PacketListenerAbstract {
    private final LogicGuard plugin;

    public LogicPacketListener(LogicGuard plugin) {
        super(PacketListenerPriority.NORMAL);
        this.plugin = plugin;
    }

    @Override
    public void onPacketReceive(PacketReceiveEvent event) {
        User user = event.getUser();
        if (user == null) return;
        UUID uuid = user.getUUID();
        if (uuid == null) return;

        PacketChecksConfig checks = plugin.packetChecksConfig();
        if (checks.logicEnabled() && event.getPacketType() == PacketType.Play.Client.HELD_ITEM_CHANGE
                && checks.heldSlotEnabled()) {
            WrapperPlayClientHeldItemChange wrapper = new WrapperPlayClientHeldItemChange(event);
            int slot = wrapper.getSlot();
            PacketInvariantState state = plugin.packetState(uuid);
            boolean accepted = state.acceptHeldSlot(slot);
            if (!accepted) {
                if (checks.cancelHeldSlot()) event.setCancelled(true);
                String why = slot < 0 || slot > 8 ? "slot outside hotbar range: " + slot
                        : "redundant held-slot packet for already-selected slot " + slot;
                plugin.offerPacketObservation(PacketObservation.violation(uuid, "HeldSlot", why));
            }
            return;
        }

        if (checks.logicEnabled() && checks.teleportAckEnabled()
                && event.getPacketType() == PacketType.Play.Client.TELEPORT_CONFIRM) {
            WrapperPlayClientTeleportConfirm wrapper = new WrapperPlayClientTeleportConfirm(event);
            TeleportAckTracker.Confirmation confirmation =
                    plugin.teleportAckState(uuid).confirm(wrapper.getTeleportId());
            if (confirmation == TeleportAckTracker.Confirmation.UNEXPECTED) {
                if (checks.cancelUnexpectedTeleportConfirmations()) event.setCancelled(true);
                plugin.offerPacketObservation(PacketObservation.violation(uuid, "TeleportAck",
                        "confirmation for unknown or already-acknowledged teleport id "
                                + wrapper.getTeleportId()));
            }
            return;
        }

        if (checks.logicEnabled() && event.getPacketType() == PacketType.Play.Client.ENTITY_ACTION
                && checks.entityActionEnabled()) {
            WrapperPlayClientEntityAction wrapper = new WrapperPlayClientEntityAction(event);
            String action = wrapper.getAction().name();
            PacketInvariantState state = plugin.packetState(uuid);
            if (!state.acceptAction(action)) {
                if (checks.cancelEntityAction()) event.setCancelled(true);
                plugin.offerPacketObservation(PacketObservation.violation(uuid, "EntityAction",
                        "redundant player-state transition: " + action));
            }
            return;
        }

        if (!checks.movementPacketEnabled()) return;

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_INPUT) {
            WrapperPlayClientPlayerInput wrapper = new WrapperPlayClientPlayerInput(event);
            MovementEngine.Input input = new MovementEngine.Input(
                    wrapper.isForward(), wrapper.isBackward(), wrapper.isLeft(), wrapper.isRight(),
                    wrapper.isJump(), wrapper.isShift(), wrapper.isSprint(), true);
            plugin.offerPacketObservation(PacketObservation.input(uuid, System.nanoTime(), input));
            return;
        }

        if (event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION) {
            WrapperPlayClientPlayerPosition wrapper = new WrapperPlayClientPlayerPosition(event);
            var position = wrapper.getPosition();
            handlePosition(event, uuid, position.getX(), position.getY(), position.getZ(), 0, 0, false);
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_ROTATION) {
            WrapperPlayClientPlayerRotation wrapper = new WrapperPlayClientPlayerRotation(event);
            handleRotation(event, uuid, wrapper.getYaw(), wrapper.getPitch());
        } else if (event.getPacketType() == PacketType.Play.Client.PLAYER_POSITION_AND_ROTATION) {
            WrapperPlayClientPlayerPositionAndRotation wrapper = new WrapperPlayClientPlayerPositionAndRotation(event);
            var position = wrapper.getPosition();
            handlePosition(event, uuid, position.getX(), position.getY(), position.getZ(),
                    wrapper.getYaw(), wrapper.getPitch(), true);
        }
    }

    private void handleRotation(PacketReceiveEvent event, UUID uuid, float yaw, float pitch) {
        PacketChecksConfig checks = plugin.packetChecksConfig();
        boolean valid = Float.isFinite(yaw) && Float.isFinite(pitch)
                && Math.abs(pitch) <= checks.maxAbsolutePitch();
        if (!valid) {
            if (checks.cancelInvalidMovement()) event.setCancelled(true);
            plugin.offerPacketObservation(PacketObservation.violation(uuid, "RotationPacket",
                    "non-finite rotation or pitch outside configured bounds"));
            return;
        }
        plugin.offerPacketObservation(PacketObservation.rotation(uuid, System.nanoTime(), yaw, pitch));
    }

    private void handlePosition(PacketReceiveEvent event, UUID uuid, double x, double y, double z,
                                float yaw, float pitch, boolean hasRotation) {
        PacketChecksConfig checks = plugin.packetChecksConfig();
        double maxCoordinate = checks.maxAbsoluteCoordinate();
        double maxPitch = checks.maxAbsolutePitch();
        boolean finite = Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z)
                && (!hasRotation || Float.isFinite(yaw) && Float.isFinite(pitch));
        boolean inRange = Math.abs(x) <= maxCoordinate && Math.abs(y) <= maxCoordinate
                && Math.abs(z) <= maxCoordinate && (!hasRotation || Math.abs(pitch) <= maxPitch);
        if (!finite || !inRange) {
            if (checks.cancelInvalidMovement()) event.setCancelled(true);
            plugin.offerPacketObservation(PacketObservation.violation(uuid, "MovementPacket",
                    finite ? "coordinate or pitch outside protocol-safe bounds"
                            : "non-finite movement coordinate/rotation"));
            return;
        }
        plugin.offerPacketObservation(PacketObservation.movement(uuid, System.nanoTime(), x, y, z,
                yaw, pitch, hasRotation));
    }
}
