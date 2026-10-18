package dev.noahcode.nexaac.listener;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.manager.CheckManager;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.Material;

public class MovementListener implements Listener {

    private final NexaAC plugin;
    private final CheckManager checkManager;

    public MovementListener(NexaAC plugin, CheckManager checkManager) {
        this.plugin = plugin;
        this.checkManager = checkManager;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        
        // Handle ban animation freeze
        if (plugin.getPunishmentManager().isUndergoingBanAnimation(player.getUniqueId())) {
            Location animLoc = plugin.getPunishmentManager().getAnimationLocation(player.getUniqueId());
            if (animLoc != null) {
                event.setTo(animLoc);
            }
            return;
        }

        if (plugin.shouldBypass(player)) return;

        // Handle frozen players
        if (plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
            Location freezeLoc = plugin.getHistoryAndFreezeManager().getFreezeLocation(player.getUniqueId());
            if (freezeLoc != null) {
                // If they moved away, TP them back
                if (event.getFrom().distanceSquared(event.getTo()) > 0.01) {
                    event.setTo(freezeLoc);
                }
            }
            return; // Skip anti-cheat checking while frozen
        }

        PlayerData data = plugin.getPlayerDataManager().getData(player);

        // Update flags from potion effects
        data.hasSpeedEffect = player.hasPotionEffect(PotionEffectType.SPEED);
        data.hasSlownessEffect = player.hasPotionEffect(PotionEffectType.SLOWNESS);
        data.hasJumpBoostEffect = player.hasPotionEffect(PotionEffectType.JUMP_BOOST);
        data.isFlying = player.isFlying();
        data.inVehicle = player.isInsideVehicle();

        // Check if wearing elytra and boosting
        data.hasElytra = player.isGliding();

        // Update movement data
        if (event.getTo() != null) {
            data.updateMovement(event.getTo(), player.isOnGround());
        }

        // Update rotation
        if (event.getTo() != null) {
            data.updateRotation(event.getTo().getYaw(), event.getTo().getPitch());
        }

        // Run checks
        if (System.currentTimeMillis() - data.lastTeleportTime > 500L) {
            checkManager.flyVertical.handleMovement(player, data);
            checkManager.speed.handleMovement(player, data);
            checkManager.noFall.handleMovement(player, data);
            checkManager.velocity.handleMovement(player, data);

            // New advanced movement checks
            checkManager.jesus.handleMovement(player, data);
            checkManager.step.handleMovement(player, data);
            checkManager.airJump.handleMovement(player, data);
            checkManager.strafe.handleMovement(player, data);
        }
        checkManager.badPackets.handleRotation(player, data,
                event.getTo() != null ? event.getTo().getYaw() : 0,
                event.getTo() != null ? event.getTo().getPitch() : 0);
        checkManager.badPackets.handleInventoryMove(player, data);

        // ESP check — runs every ~10 movement packets to save performance
        data.espTickCounter++;
        if (data.espTickCounter >= 10) {
            data.espTickCounter = 0;
            checkManager.esp.handleMovement(player, data);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onTeleport(PlayerTeleportEvent event) {
        Player player = event.getPlayer();
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        // Reset tracking after teleport to avoid false positives
        data.lastLocation = event.getTo();
        data.airTicks = 0;
        data.fallDistance = 0;
        data.expectingVelocity = false;
        data.timerBalance = 0;
        data.timerFastSamples = 0;
        data.speedBuffer = 0;
        data.flyVerticalBuffer = 0;
        data.noFallBuffer = 0;
        data.lastTeleportTime = System.currentTimeMillis();
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        if (plugin.shouldBypass(player)) return;
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        checkManager.scaffold.handleBlockPlace(player, data, event.getBlock());
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (!plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
            return;
        }

        String quitReason = event.getReason().name();
        boolean disconnected = "DISCONNECTED".equals(quitReason);
        boolean timedOut = "TIMED_OUT".equals(quitReason) || "ERRONEOUS_STATE".equals(quitReason) || "KICKED".equals(quitReason);

        if (disconnected || (timedOut && plugin.getConfig().getBoolean("freeze.ban-on-timeout", false))) {
            plugin.getHistoryAndFreezeManager().unfreezePlayer(player);
            String duration = plugin.getConfig().getString("freeze.ban-duration", "30d");
            plugin.getPunishmentManager().executeBan(player, "FreezeBypass", duration, "Console");
            return;
        }

        if (timedOut) {
            for (Player staff : org.bukkit.Bukkit.getOnlinePlayers()) {
                if (staff.hasPermission("nexaac.admin")) {
                    staff.sendMessage("§8[§c§lNexaAC§8] §e" + player.getName() + " left while frozen (" + quitReason + "). Freeze state will resume on rejoin.");
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityCombust(org.bukkit.event.entity.EntityCombustEvent event) {
        if (event.getEntity().hasMetadata("nexaac_honeypot")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClose(org.bukkit.event.inventory.InventoryCloseEvent event) {
        if (event.getPlayer() instanceof Player player) {
            if (plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
                if (player.hasMetadata("freeze_chat_unlocked")) return;
                
                // Prevent scheduling multiple tasks if the player spams ESC
                if (player.hasMetadata("freeze_gui_scheduled")) return;
                
                player.setMetadata("freeze_gui_scheduled", new org.bukkit.metadata.FixedMetadataValue(plugin, true));
                
                // Reopen the lock inventory on the next tick
                org.bukkit.Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline() && plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
                        if (!player.hasMetadata("freeze_chat_unlocked")) {
                            plugin.getHistoryAndFreezeManager().openFreezeScreen(player);
                        }
                    }
                    player.removeMetadata("freeze_gui_scheduled", plugin);
                });
            }
        }
    }

    @EventHandler
    public void onInventoryClick(org.bukkit.event.inventory.InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            if (plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
                event.setCancelled(true);
                if (event.getCurrentItem() != null && event.getCurrentItem().getType() == Material.PAPER) {
                    // Unlock chat for 20 seconds
                    player.setMetadata("freeze_chat_unlocked", new org.bukkit.metadata.FixedMetadataValue(plugin, true));
                    player.closeInventory();
                    player.sendMessage("");
                    player.sendMessage("§8[§b❄ Freeze Chat§8] §eYour screen is unlocked for 20 seconds! Open chat and type your message now.");
                    player.sendMessage("");
                    
                    org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        if (player.isOnline() && plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId()) && player.hasMetadata("freeze_chat_unlocked")) {
                            player.removeMetadata("freeze_chat_unlocked", plugin);
                            plugin.getHistoryAndFreezeManager().openFreezeScreen(player);
                            player.sendMessage("§8[§b❄ Freeze Chat§8] §cScreen relocked.");
                        }
                    }, 400L); // 20 seconds
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onPlayerJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.getHistoryAndFreezeManager().checkPlayerVPN(player);
        if (plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
            plugin.getHistoryAndFreezeManager().openFreezeScreen(player);
            player.sendMessage("§8[§b❄ Freeze§8] §eYour investigation freeze has been restored.");
        }
    }
}
