package dev.logicguard.command;

import dev.logicguard.LogicGuard;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public final class LogicGuardCommand implements CommandExecutor {
    private final LogicGuard plugin;

    public LogicGuardCommand(LogicGuard plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("logicguard.admin")) {
            sender.sendMessage("§cYou do not have permission.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            plugin.reloadConfig();
            plugin.refreshPacketChecksConfig();
            sender.sendMessage("§aLogicGuard configuration reloaded.");
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("info")) {
            sender.sendMessage("§b§lLogicGuard §7v" + plugin.getPluginMeta().getVersion());
            sender.sendMessage("§7Tracked players: §f" + plugin.dataSize());
            sender.sendMessage("§7Packet queue: §f" + plugin.packetQueueSize());
            sender.sendMessage("§7Dropped observations: §f" + plugin.droppedObservations());
            sender.sendMessage("§7Packet layer: §aPacketEvents active");
            sender.sendMessage("§7Movement: §fconservative packet kinematic envelope");
            return true;
        }
        sender.sendMessage("§e/logicguard <info|reload>");
        return true;
    }
}
