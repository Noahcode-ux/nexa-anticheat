package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class TrapManager implements Listener {

    private final NexaAC plugin;
    // Trapped suspects: Suspect UUID -> list of original block states to restore
    private final Map<UUID, List<BlockState>> activeTraps = new ConcurrentHashMap<>();
    // Suspect UUID -> Center location of the trap box
    private final Map<UUID, Location> trapCenters = new ConcurrentHashMap<>();

    public TrapManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public boolean isTrapped(UUID uuid) {
        return activeTraps.containsKey(uuid);
    }

    /**
     * Toggles a trap box around a target player.
     */
    public boolean toggleTrap(Player suspect) {
        UUID uuid = suspect.getUniqueId();
        if (isTrapped(uuid)) {
            removeTrap(uuid);
            return false; // Untrapped
        } else {
            createTrap(suspect);
            return true; // Trapped
        }
    }

    private void createTrap(Player suspect) {
        UUID uuid = suspect.getUniqueId();
        Location center = suspect.getLocation().getBlock().getLocation().add(0.5, 0, 0.5);
        List<BlockState> originalStates = new ArrayList<>();
        
        // Spawn a 5x5x4 hollow box of glass
        int radius = 2;
        int height = 3;
        for (int x = -radius; x <= radius; x++) {
            for (int y = 0; y <= height; y++) {
                for (int z = -radius; z <= radius; z++) {
                    // Only build the hollow walls, floor, and ceiling
                    boolean isWall = Math.abs(x) == radius || Math.abs(z) == radius;
                    boolean isFloor = y == 0;
                    boolean isCeiling = y == height;
                    
                    if (isWall || isFloor || isCeiling) {
                        Block block = center.clone().add(x, y, z).getBlock();
                        originalStates.add(block.getState());
                        
                        // Set to unbreakable glass
                        block.setType(Material.GLASS);
                    }
                }
            }
        }
        
        activeTraps.put(uuid, originalStates);
        trapCenters.put(uuid, center);
        
        // Teleport suspect to the exact center to make sure they are trapped cleanly inside
        Location tpLoc = center.clone().add(0, 0.5, 0);
        tpLoc.setYaw(suspect.getLocation().getYaw());
        tpLoc.setPitch(suspect.getLocation().getPitch());
        suspect.teleport(tpLoc);
        
        suspect.sendMessage("§c§l⚠ YOU HAVE BEEN TRAPPED BY AN ADMIN! DO NOT LOG OUT! ⚠");
        suspect.playSound(suspect.getLocation(), Sound.BLOCK_ANVIL_LAND, 1.0f, 1.0f);
    }

    public void removeTrap(UUID uuid) {
        List<BlockState> states = activeTraps.remove(uuid);
        trapCenters.remove(uuid);
        if (states != null) {
            // Restore block states in reverse order
            for (BlockState state : states) {
                state.update(true, false);
            }
        }
    }

    public void clearAll() {
        new HashSet<>(activeTraps.keySet()).forEach(this::removeTrap);
    }

    @EventHandler
    public void onBlockBreak(org.bukkit.event.block.BlockBreakEvent event) {
        if (activeTraps.isEmpty()) return;
        Location blockLoc = event.getBlock().getLocation();
        for (List<BlockState> states : activeTraps.values()) {
            for (BlockState state : states) {
                if (state.getLocation().equals(blockLoc)) {
                    event.setCancelled(true);
                    event.getPlayer().sendMessage("§cYou cannot break this block while trapped!");
                    return;
                }
            }
        }
    }

    @EventHandler
    public void onAdminDropItem(PlayerDropItemEvent event) {
        Player admin = event.getPlayer();
        // Check if admin is in Admin Mode (stealth)
        if (!plugin.getAdminModeManager().isInAdminMode(admin)) return;

        Item droppedEntity = event.getItemDrop();
        ItemStack item = droppedEntity.getItemStack();
        if (item.getType() != Material.DIAMOND) return;

        // Check if dropped near any active trap center
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!droppedEntity.isValid()) return;
            Location dropLoc = droppedEntity.getLocation();

            for (Map.Entry<UUID, Location> entry : trapCenters.entrySet()) {
                UUID suspectUuid = entry.getKey();
                Location center = entry.getValue();

                if (dropLoc.getWorld().equals(center.getWorld()) && dropLoc.distance(center) <= 3.5) {
                    Player suspect = Bukkit.getPlayer(suspectUuid);
                    if (suspect != null && suspect.isOnline()) {
                        // Delete the dropped diamond
                        droppedEntity.remove();
                        
                        // Ban the suspect!
                        String funnyBanScreen = org.bukkit.ChatColor.translateAlternateColorCodes('&',
                                "&d&lNexaAC &8» &4&lBOXED & BANISHED\n\n" +
                                "&cAn admin dropped the ban hammer diamond on your head!\n" +
                                "&7Trapped suspect: &f" + suspect.getName() + "\n" +
                                "&7Status: &eGet Boxed, L\n\n" +
                                "&8Appeal at: discord.gg/yourserver");
                        
                        // Execute ban via command or direct kick
                        Bukkit.getScheduler().runTask(plugin, () -> {
                            // Execute ban commands
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tempban " + suspect.getName() + " 30d Trapped & Banished by Admin");
                            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "ban " + suspect.getName() + " Trapped & Banished by Admin");
                            suspect.kickPlayer(funnyBanScreen);
                            
                            // Remove trap blocks
                            removeTrap(suspectUuid);
                            
                            // Broadcast and play explosion effect
                            admin.sendMessage("§a✔ Successfully boxed & banished suspect: " + suspect.getName());
                            admin.playSound(admin.getLocation(), Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.2f);
                            admin.getWorld().createExplosion(center.clone().add(0, 1, 0), 0.0F, false);
                        });
                        break;
                    }
                }
            }
        }, 10L); // check after 10 ticks (0.5 seconds) to allow the diamond to land on top/inside the box
    }

    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent event) {
        removeTrap(event.getPlayer().getUniqueId());
    }
}
