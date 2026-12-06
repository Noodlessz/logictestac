package dev.logicguard.movement;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

/**
 * Server-thread movement-mode classification. Only WALKING is currently handled by the
 * land-motion predictor. Modes requiring their own vanilla integrator are deliberately marked
 * as dedicated modes so they cannot accidentally be checked with walking equations.
 */
public final class MovementEnvironment {
    private MovementEnvironment() { }

    public enum Mode {
        WALKING,
        CREATIVE_FLIGHT,
        SPECTATOR,
        GLIDING,
        VEHICLE,
        SWIMMING,
        WATER,
        LAVA,
        CLIMBING,
        BUBBLE_COLUMN,
        RIPTIDE,
        LEVITATION,
        SLIME_BOUNCE,
        DEAD_OR_SLEEPING
    }

    public static Mode classify(Player player) {
        if (player == null) return Mode.DEAD_OR_SLEEPING;
        GameMode gameMode = player.getGameMode();
        if (gameMode == GameMode.SPECTATOR) return Mode.SPECTATOR;
        if (gameMode == GameMode.CREATIVE || player.isFlying()) return Mode.CREATIVE_FLIGHT;
        if (player.isDead() || player.isSleeping()) return Mode.DEAD_OR_SLEEPING;
        if (player.isGliding()) return Mode.GLIDING;
        if (player.isInsideVehicle()) return Mode.VEHICLE;
        if (player.isRiptiding()) return Mode.RIPTIDE;
        if (player.isInBubbleColumn()) return Mode.BUBBLE_COLUMN;
        if (player.hasPotionEffect(PotionEffectType.LEVITATION)) return Mode.LEVITATION;
        if (player.isClimbing()) return Mode.CLIMBING;
        if (player.isSwimming()) return Mode.SWIMMING;
        if (player.isInWater()) return Mode.WATER;
        if (player.isInLava()) return Mode.LAVA;

        Material feet = player.getLocation().getBlock().getType();
        Material below = player.getLocation().getBlock().getRelative(BlockFace.DOWN).getType();
        if (feet == Material.SLIME_BLOCK || below == Material.SLIME_BLOCK) {
            return Mode.SLIME_BOUNCE;
        }
        return Mode.WALKING;
    }

    public static boolean requiresDedicatedSimulation(Mode mode) {
        return mode != Mode.WALKING;
    }
}
