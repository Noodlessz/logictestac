package dev.logicguard.listener;

import dev.logicguard.LogicGuard;
import dev.logicguard.data.PlayerDataManager;
import dev.logicguard.packet.PacketInvariantState;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.event.player.PlayerToggleSprintEvent;
import org.bukkit.event.player.PlayerVelocityEvent;

public final class PlayerLifecycleListener implements Listener {
    private final LogicGuard plugin;
    private final PlayerDataManager dataManager;

    public PlayerLifecycleListener(LogicGuard plugin, PlayerDataManager dataManager) {
        this.plugin = plugin;
        this.dataManager = dataManager;
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        dataManager.join(player);
        plugin.registerPacketState(player);
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        dataManager.remove(event.getPlayer());
        plugin.removePacketState(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (event.getTo() != null) dataManager.reset(event.getPlayer(), event.getTo(),
                plugin.getConfig().getLong("movement.setback-grace-ms", 500));
    }

    @EventHandler public void onRespawn(PlayerRespawnEvent event) {
        dataManager.reset(event.getPlayer(), event.getRespawnLocation(), 750);
    }

    @EventHandler public void onWorldChange(PlayerChangedWorldEvent event) {
        Player player = event.getPlayer();
        dataManager.reset(player, player.getLocation(), 750);
    }

    @EventHandler public void onGameMode(PlayerGameModeChangeEvent event) {
        Player player = event.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin,
                () -> dataManager.reset(player, player.getLocation(), 750));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVelocity(PlayerVelocityEvent event) {
        dataManager.get(event.getPlayer()).recordVelocityImpulse(event.getVelocity(), event.getPlayer().isOnGround());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeldSlot(PlayerItemHeldEvent event) {
        PacketInvariantState state = plugin.packetState(event.getPlayer().getUniqueId());
        // If another plugin cancelled the change, restore the invariant to the actual old slot.
        state.setSelectedSlot(event.isCancelled() ? event.getPreviousSlot() : event.getNewSlot());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSprint(PlayerToggleSprintEvent event) {
        plugin.packetState(event.getPlayer().getUniqueId()).setSprinting(
                event.isCancelled() ? event.getPlayer().isSprinting() : event.isSprinting());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSneak(PlayerToggleSneakEvent event) {
        plugin.packetState(event.getPlayer().getUniqueId()).setSneaking(
                event.isCancelled() ? event.getPlayer().isSneaking() : event.isSneaking());
    }
}
