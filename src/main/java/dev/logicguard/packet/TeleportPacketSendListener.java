package dev.logicguard.packet;

import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerPlayerPositionAndLook;
import dev.logicguard.LogicGuard;

import java.util.UUID;

/** Observes final outbound correction packets without modifying them. */
public final class TeleportPacketSendListener extends PacketListenerAbstract {
    private final LogicGuard plugin;

    public TeleportPacketSendListener(LogicGuard plugin) {
        super(PacketListenerPriority.MONITOR);
        this.plugin = plugin;
    }

    @Override
    public void onPacketSend(PacketSendEvent event) {
        if (event.isCancelled()) return;
        if (event.getPacketType() != PacketType.Play.Server.PLAYER_POSITION_AND_LOOK) return;
        PacketChecksConfig checks = plugin.packetChecksConfig();
        if (!checks.logicEnabled() || !checks.teleportAckEnabled()) return;
        User user = event.getUser();
        if (user == null) return;
        UUID uuid = user.getUUID();
        if (uuid == null) return;
        WrapperPlayServerPlayerPositionAndLook wrapper =
                new WrapperPlayServerPlayerPositionAndLook(event);
        plugin.teleportAckState(uuid).recordServerTeleport(wrapper.getTeleportId());
    }
}
