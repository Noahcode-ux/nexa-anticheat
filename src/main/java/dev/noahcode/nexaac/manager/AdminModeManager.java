package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Admin stealth mode — makes the admin invisible to all players,
 * puts them in creative so they can interact with blocks/elytra/fly,
 * saves and restores their location, inventory, and gamemode.
 */
public class AdminModeManager implements Listener {

    private final NexaAC plugin;

    // Stores the admin's state before entering admin mode
    private final Map<UUID, AdminSnapshot> snapshots = new ConcurrentHashMap<>();

    public AdminModeManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    /**
     * Toggle admin mode on/off.
     * Returns true if toggled ON, false if toggled OFF.
     */
    public boolean toggle(Player admin) {
        if (isInAdminMode(admin)) {
            exitAdminMode(admin);
            return false;
        } else {
            enterAdminMode(admin);
            return true;
        }
    }

    public boolean isInAdminMode(Player player) {
        return snapshots.containsKey(player.getUniqueId());
    }

    private void enterAdminMode(Player admin) {
        // 1. Save snapshot of current state
        AdminSnapshot snapshot = new AdminSnapshot(
                admin.getLocation().clone(),
                admin.getGameMode(),
                admin.getInventory().getContents().clone(),
                admin.getInventory().getArmorContents().clone(),
                admin.getInventory().getItemInOffHand().clone(),
                admin.getExp(),
                admin.getLevel(),
                admin.getHealth(),
                admin.getFoodLevel(),
                admin.getSaturation()
        );
        // Deep clone inventory items
        for (int i = 0; i < snapshot.inventoryContents.length; i++) {
            if (snapshot.inventoryContents[i] != null) {
                snapshot.inventoryContents[i] = snapshot.inventoryContents[i].clone();
            }
        }
        for (int i = 0; i < snapshot.armorContents.length; i++) {
            if (snapshot.armorContents[i] != null) {
                snapshot.armorContents[i] = snapshot.armorContents[i].clone();
            }
        }
        snapshots.put(admin.getUniqueId(), snapshot);

        // 2. Set gamemode
        String gmName = plugin.getConfig().getString("admin-mode.gamemode", "CREATIVE");
        try {
            admin.setGameMode(GameMode.valueOf(gmName.toUpperCase()));
        } catch (Exception e) {
            admin.setGameMode(GameMode.CREATIVE);
        }

        // 3. Vanish — hide from all non-admin players
        if (plugin.getConfig().getBoolean("admin-mode.vanish", true)) {
            for (Player online : Bukkit.getOnlinePlayers()) {
                if (!online.equals(admin) && !online.hasPermission("nexaac.admin")) {
                    online.hidePlayer(plugin, admin);
                }
            }
        }

        // 4. Night vision
        if (plugin.getConfig().getBoolean("admin-mode.night-vision", true)) {
            admin.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, Integer.MAX_VALUE, 0, false, false, false));
        }

        // 5. Messages
        String enterMsg = color(plugin.getConfig().getString("admin-mode.enter-message",
                "&a&l✔ Admin Mode &8— &7You are now invisible. Fly around and investigate."));
        admin.sendMessage(enterMsg);

        // 6. Notify other admins
        String notifyMsg = color(plugin.getConfig().getString("admin-mode.notify-enter",
                        "&8[&c&lNexaAC&8] &f{admin} &7entered admin mode.")
                .replace("{admin}", admin.getName()));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("nexaac.admin") && !staff.equals(admin)) {
                staff.sendMessage(notifyMsg);
            }
        }

        // 7. Sound
        admin.playSound(admin.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.5f);

        // 8. Action bar reminder
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!isInAdminMode(admin) || !admin.isOnline()) {
                task.cancel();
                return;
            }
            admin.sendActionBar(color("&c&l⚡ ADMIN MODE &8— &7Type &f/nac admin &7to exit"));
        }, 0L, 40L);
    }

    private void exitAdminMode(Player admin) {
        AdminSnapshot snapshot = snapshots.remove(admin.getUniqueId());
        if (snapshot == null) return;

        // 1. Teleport back to original location
        admin.teleport(snapshot.location);

        // 2. Restore gamemode
        admin.setGameMode(snapshot.gameMode);

        // 3. Restore inventory
        admin.getInventory().clear();
        admin.getInventory().setContents(snapshot.inventoryContents);
        admin.getInventory().setArmorContents(snapshot.armorContents);
        admin.getInventory().setItemInOffHand(snapshot.offHand);

        // 4. Restore stats
        admin.setExp(snapshot.exp);
        admin.setLevel(snapshot.level);
        admin.setHealth(Math.min(snapshot.health, admin.getMaxHealth()));
        admin.setFoodLevel(snapshot.food);
        admin.setSaturation(snapshot.saturation);

        // 5. Remove night vision
        admin.removePotionEffect(PotionEffectType.NIGHT_VISION);

        // 6. Un-vanish — show to all players again
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!online.equals(admin)) {
                online.showPlayer(plugin, admin);
            }
        }

        // 7. Messages
        String exitMsg = color(plugin.getConfig().getString("admin-mode.exit-message",
                "&c&l✘ Admin Mode &8— &7Returned to your previous position and inventory."));
        admin.sendMessage(exitMsg);

        String notifyMsg = color(plugin.getConfig().getString("admin-mode.notify-exit",
                        "&8[&c&lNexaAC&8] &f{admin} &7exited admin mode.")
                .replace("{admin}", admin.getName()));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("nexaac.admin") && !staff.equals(admin)) {
                staff.sendMessage(notifyMsg);
            }
        }

        // 8. Sound
        admin.playSound(admin.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 0.8f);
    }

    /**
     * Handle new player joining — hide admins in admin mode from them.
     */
    public void handlePlayerJoin(Player player) {
        if (player.hasPermission("nexaac.admin")) return;
        for (UUID adminUuid : snapshots.keySet()) {
            Player admin = Bukkit.getPlayer(adminUuid);
            if (admin != null && admin.isOnline()) {
                player.hidePlayer(plugin, admin);
            }
        }
    }

    /**
     * Force exit all admins from admin mode (for plugin disable).
     */
    public void forceExitAll() {
        for (UUID uuid : new HashSet<>(snapshots.keySet())) {
            Player admin = Bukkit.getPlayer(uuid);
            if (admin != null && admin.isOnline()) {
                exitAdminMode(admin);
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (snapshots.containsKey(event.getPlayer().getUniqueId())) {
            exitAdminMode(event.getPlayer());
        }
    }

    public Set<UUID> getAdminsInMode() {
        return Collections.unmodifiableSet(snapshots.keySet());
    }

    private String color(String msg) {
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    /**
     * Stores the admin's state before entering admin mode.
     */
    private static class AdminSnapshot {
        final Location location;
        final GameMode gameMode;
        final ItemStack[] inventoryContents;
        final ItemStack[] armorContents;
        final ItemStack offHand;
        final float exp;
        final int level;
        final double health;
        final int food;
        final float saturation;

        AdminSnapshot(Location location, GameMode gameMode, ItemStack[] inv, ItemStack[] armor,
                      ItemStack offHand, float exp, int level, double health, int food, float saturation) {
            this.location = location;
            this.gameMode = gameMode;
            this.inventoryContents = inv;
            this.armorContents = armor;
            this.offHand = offHand;
            this.exp = exp;
            this.level = level;
            this.health = health;
            this.food = food;
            this.saturation = saturation;
        }
    }
}
