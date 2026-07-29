package dev.noahcode.nexaac.checks.movement;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerMoveEvent;

public class PhaseCheck extends Check implements Listener {

    public PhaseCheck(NexaAC plugin) {
        super(plugin, "phase", "wall", "Moving through solid blocks");
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (!isEnabled()) return;
        
        Player player = event.getPlayer();
        if (player.getGameMode().name().equals("SPECTATOR") || player.getGameMode().name().equals("CREATIVE")) return;
        if (player.isFlying() || plugin.shouldBypass(player)) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        // Optimize: Only check block states if player actually crossed block boundaries
        if (from.getBlockX() == to.getBlockX() && 
            from.getBlockY() == to.getBlockY() && 
            from.getBlockZ() == to.getBlockZ()) {
            return;
        }
        
        // Detect if player has a low height pose (crawling, swimming, gliding/flying)
        boolean isCrawlingOrSwimming = player.isSwimming();
        try {
            String poseName = player.getPose().name();
            isCrawlingOrSwimming = isCrawlingOrSwimming 
                || poseName.equalsIgnoreCase("CRAWLING") 
                || poseName.equalsIgnoreCase("SWIMMING") 
                || poseName.equalsIgnoreCase("FALL_FLYING");
        } catch (Throwable ignored) {}
        
        // Check player's lower body (legs) and upper body (waist/chest) rather than top of head
        // This prevents false flags when hitting/bumping heads on ceilings during jumps
        Block legsBlock = to.clone().add(0, 0.2, 0).getBlock();
        Block torsoBlock = to.clone().add(0, 1.0, 0).getBlock();
        
        if (isSolid(legsBlock.getType()) && !isInteractive(legsBlock.getType())) {
            PlayerData data = plugin.getPlayerDataManager().getData(player);
            int vlWeight = plugin.getConfig().getInt("checks.phase.vl-weight", 5);
            flag(player, data, "block=" + legsBlock.getType().name() + " (legs)", vlWeight);
            setback(player, data);
            event.setTo(event.getFrom());
        } else if (!isCrawlingOrSwimming && isSolid(torsoBlock.getType()) && !isInteractive(torsoBlock.getType())) {
            PlayerData data = plugin.getPlayerDataManager().getData(player);
            int vlWeight = plugin.getConfig().getInt("checks.phase.vl-weight", 5);
            flag(player, data, "block=" + torsoBlock.getType().name() + " (torso)", vlWeight);
            setback(player, data);
            event.setTo(event.getFrom());
        }
    }

    private boolean isSolid(Material material) {
        return material.isSolid() && material.isOccluding();
    }

    private boolean isInteractive(Material material) {
        String name = material.name();
        return name.contains("DOOR") || name.contains("GATE") || name.contains("TRAPDOOR") 
               || name.contains("FENCE") || name.contains("GLASS") || name.contains("STAIRS")
               || name.contains("SLAB") || name.contains("BED") || name.contains("CHEST")
               || name.contains("SHULKER") || name.contains("PISTON");
    }
}
