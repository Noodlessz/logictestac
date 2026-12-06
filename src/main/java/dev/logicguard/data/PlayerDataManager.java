package dev.logicguard.data;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Main-thread-owned player state. */
public final class PlayerDataManager {
    private final Map<UUID, PlayerData> players = new HashMap<>();

    public PlayerData get(Player player) {
        return players.computeIfAbsent(player.getUniqueId(), ignored -> new PlayerData(player.getLocation()));
    }

    public void join(Player player) { players.put(player.getUniqueId(), new PlayerData(player.getLocation())); }
    public void remove(Player player) { players.remove(player.getUniqueId()); }
    public void reset(Player player, Location location, long graceMillis) {
        get(player).reset(location, graceMillis);
    }
    public int size() { return players.size(); }
}
