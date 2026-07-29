package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import dev.noahcode.nexaac.data.PlayerData;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

public class AdminToolManager implements Listener {

    private final NexaAC plugin;

    // Active CPS monitors: Admin UUID -> Suspect UUID
    public final Map<UUID, UUID> cpsMonitors = new ConcurrentHashMap<>();
    // Active Aim Visualizers: Admin UUID -> Suspect UUID
    public final Map<UUID, UUID> aimVisualizers = new ConcurrentHashMap<>();

    public AdminToolManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
        startTasks();
    }

    private void startTasks() {
        // Task for Action Bar CPS updates and Aim Particles
        new BukkitRunnable() {
            @Override
            public void run() {
                // CPS Monitors
                for (Map.Entry<UUID, UUID> entry : cpsMonitors.entrySet()) {
                    Player admin = Bukkit.getPlayer(entry.getKey());
                    Player suspect = Bukkit.getPlayer(entry.getValue());
                    if (admin == null || suspect == null || !admin.isOnline() || !suspect.isOnline()) {
                        cpsMonitors.remove(entry.getKey());
                        continue;
                    }
                    
                    int cps = plugin.getPlayerDataManager().getData(suspect).getCPS();
                    String msg = ChatColor.translateAlternateColorCodes('&', 
                        "&8[&d&lCPS Monitor&8] &f" + suspect.getName() + " &7is clicking at &e" + cps + " CPS");
                    
                    // Send action bar (using modern spigot API)
                    admin.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR, 
                        net.md_5.bungee.api.chat.TextComponent.fromLegacyText(msg));
                }

                // Aim Visualizers
                for (Map.Entry<UUID, UUID> entry : aimVisualizers.entrySet()) {
                    Player admin = Bukkit.getPlayer(entry.getKey());
                    Player suspect = Bukkit.getPlayer(entry.getValue());
                    if (admin == null || suspect == null || !admin.isOnline() || !suspect.isOnline()) {
                        aimVisualizers.remove(entry.getKey());
                        continue;
                    }

                    // Draw a laser from suspect eyes
                    Location eyeLoc = suspect.getEyeLocation();
                    org.bukkit.util.Vector direction = eyeLoc.getDirection().normalize().multiply(0.5);
                    Location current = eyeLoc.clone();
                    
                    for (int i = 0; i < 15; i++) {
                        current.add(direction);
                        admin.spawnParticle(Particle.FLAME, current, 1, 0.0, 0.0, 0.0, 0.0);
                    }
                }
            }
        }.runTaskTimer(plugin, 0L, 5L); // run every 5 ticks (1/4 second)
    }

    public void toggleCpsMonitor(Player admin, Player suspect) {
        if (cpsMonitors.containsKey(admin.getUniqueId()) && cpsMonitors.get(admin.getUniqueId()).equals(suspect.getUniqueId())) {
            cpsMonitors.remove(admin.getUniqueId());
            admin.sendMessage(ChatColor.RED + "Turned off CPS monitor for " + suspect.getName());
        } else {
            cpsMonitors.put(admin.getUniqueId(), suspect.getUniqueId());
            admin.sendMessage(ChatColor.GREEN + "Turned on CPS monitor for " + suspect.getName());
        }
    }

    public void toggleAimVisualizer(Player admin, Player suspect) {
        if (aimVisualizers.containsKey(admin.getUniqueId()) && aimVisualizers.get(admin.getUniqueId()).equals(suspect.getUniqueId())) {
            aimVisualizers.remove(admin.getUniqueId());
            admin.sendMessage(ChatColor.RED + "Turned off Aim Visualizer for " + suspect.getName());
        } else {
            aimVisualizers.put(admin.getUniqueId(), suspect.getUniqueId());
            admin.sendMessage(ChatColor.GREEN + "Turned on Aim Visualizer for " + suspect.getName());
        }
    }

    public void runXrayCheck(Player admin, Player suspect) {
        if (System.currentTimeMillis() >= 0L) {
            PlayerData data = plugin.getPlayerDataManager().getData(suspect);
            int stone = suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.STONE);
            int diamond = suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.DIAMOND_ORE)
                    + suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.DEEPSLATE_DIAMOND_ORE);

            admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
            admin.sendMessage(ChatColor.AQUA + "X-Ray Analysis for " + suspect.getName());
            admin.sendMessage(ChatColor.GRAY + "Nexa session: " + ChatColor.WHITE + plugin.getCheckManager().antiXray.buildReport(data));
            admin.sendMessage(ChatColor.GRAY + "Vanilla lifetime stone: " + ChatColor.WHITE + stone);
            admin.sendMessage(ChatColor.AQUA + "Vanilla lifetime diamonds: " + ChatColor.WHITE + diamond);

            if (stone > 0) {
                double ratio = (double) diamond / stone * 100.0;
                String color = ratio > 3.0 ? ChatColor.RED.toString() : ChatColor.GREEN.toString();
                admin.sendMessage(ChatColor.GRAY + "Lifetime diamond ratio: " + color + String.format("%.2f%%", ratio));
                if (ratio > 3.0) {
                    admin.sendMessage(ChatColor.RED + "Warning: lifetime ratio is high. Use session hidden-ore evidence before punishing.");
                }
            } else if (diamond > 0) {
                admin.sendMessage(ChatColor.RED + "Warning: lifetime stats show diamonds without stone mined.");
            }
            admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
            return;
        }

        // Simple real-time stat simulation based on block break events
        // (In a real scenario, you'd track this in BlockBreakEvent over time)
        int stone = suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.STONE);
        int diamond = suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.DIAMOND_ORE)
                    + suspect.getStatistic(org.bukkit.Statistic.MINE_BLOCK, org.bukkit.Material.DEEPSLATE_DIAMOND_ORE);
        
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
        admin.sendMessage(ChatColor.AQUA + "⚒ X-Ray Analysis for " + suspect.getName());
        admin.sendMessage(ChatColor.GRAY + "Stone Mined: " + ChatColor.WHITE + stone);
        admin.sendMessage(ChatColor.AQUA + "Diamonds Mined: " + ChatColor.WHITE + diamond);
        
        if (stone > 0) {
            double ratio = (double) diamond / stone * 100.0;
            String color = ratio > 3.0 ? ChatColor.RED.toString() : ChatColor.GREEN.toString();
            admin.sendMessage(ChatColor.GRAY + "Diamond Ratio: " + color + String.format("%.2f%%", ratio));
            if (ratio > 3.0) {
                admin.sendMessage(ChatColor.RED + "⚠ WARNING: Ratio is extremely high (X-Ray likely)");
            }
        } else if (diamond > 0) {
            admin.sendMessage(ChatColor.RED + "⚠ WARNING: Mined diamonds without mining stone?! (X-Ray 100%)");
        }
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
    }

    public void openInventorySpy(Player admin, Player suspect) {
        admin.openInventory(suspect.getInventory());
        admin.sendMessage(ChatColor.GREEN + "Opening live inventory spy for " + suspect.getName());
    }

    public void runPingMonitor(Player admin, Player suspect) {
        int ping = suspect.getPing();
        String color = ping > 150 ? ChatColor.RED.toString() : ping > 80 ? ChatColor.YELLOW.toString() : ChatColor.GREEN.toString();
        
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
        admin.sendMessage(ChatColor.LIGHT_PURPLE + "📶 Network Analysis for " + suspect.getName());
        admin.sendMessage(ChatColor.GRAY + "Current Latency: " + color + ping + "ms");
        if (ping > 250) {
            admin.sendMessage(ChatColor.RED + "⚠ High latency detected. Player may be lagging or using FakeLag/Blink.");
        } else {
            admin.sendMessage(ChatColor.GREEN + "✔ Connection appears stable.");
        }
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
    }

    public void runHistoryCheck(Player admin, Player suspect) {
        int bans = plugin.getHistoryAndFreezeManager().getBanCount(suspect.getUniqueId());
        int totalVL = plugin.getPlayerDataManager().getData(suspect).getTotalViolations();
        
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
        admin.sendMessage(ChatColor.GOLD + "📜 History for " + suspect.getName());
        admin.sendMessage(ChatColor.GRAY + "Past Bans: " + (bans > 0 ? ChatColor.RED : ChatColor.GREEN) + bans);
        admin.sendMessage(ChatColor.GRAY + "Current Total VL: " + (totalVL > 50 ? ChatColor.RED : ChatColor.YELLOW) + totalVL);
        if (plugin.getHistoryAndFreezeManager().isStrictMode(suspect.getUniqueId())) {
            admin.sendMessage(ChatColor.DARK_RED + "⚠ Player is in STRICT MODE (Reduced thresholds)");
        }
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
    }

    public void runFreecamCheck(Player admin, Player suspect) {
        if (System.currentTimeMillis() >= 0L) {
            PlayerData data = plugin.getPlayerDataManager().getData(suspect);
            org.bukkit.block.Block target = suspect.getTargetBlockExact(6);

            admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
            admin.sendMessage(ChatColor.WHITE + "Freecam Interaction Evidence for " + suspect.getName());
            admin.sendMessage(ChatColor.GRAY + plugin.getCheckManager().antiFreecam.buildReport(data));
            if (target != null && target.getType().isSolid()) {
                admin.sendMessage(ChatColor.YELLOW + "Current aim hits: " + target.getType() + " at " +
                        target.getX() + ", " + target.getY() + ", " + target.getZ());
            } else {
                admin.sendMessage(ChatColor.GREEN + "Current aim has no solid block within 6 blocks.");
            }
            admin.sendMessage(ChatColor.GRAY + "This check auto-flags repeated block/entity interactions through solid walls.");
            admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
            return;
        }

        // Test if there are blocks blocking their line of sight
        org.bukkit.block.Block target = suspect.getTargetBlockExact(5);
        if (target != null && target.getType().isSolid()) {
            admin.sendMessage(ChatColor.RED + "Freecam Check: " + suspect.getName() + " is looking directly at a solid block (" + target.getType() + "). Keep an eye on them.");
        } else {
            admin.sendMessage(ChatColor.GREEN + "Freecam Check: " + suspect.getName() + " has clear line of sight.");
        }
    }

    public void spawnFakeEntity(Player admin, Player suspect) {
        Location loc = suspect.getLocation().add(suspect.getLocation().getDirection().multiply(-2)); // 2 blocks behind
        org.bukkit.entity.Zombie zombie = (org.bukkit.entity.Zombie) loc.getWorld().spawnEntity(loc, org.bukkit.entity.EntityType.ZOMBIE);
        zombie.setInvisible(true);
        zombie.setSilent(true);
        zombie.setAI(false);
        zombie.setCustomName("§cTestBot");
        zombie.setCustomNameVisible(false);
        
        admin.sendMessage(ChatColor.LIGHT_PURPLE + "Spawned invisible fake entity behind " + suspect.getName() + ".");
        
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (zombie != null && !zombie.isDead()) {
                zombie.remove();
            }
        }, 60L); // Remove after 3 seconds
    }

    public void runGhostBlockScan(Player admin, Player suspect) {
        Location loc = suspect.getLocation().subtract(0, 1, 0);
        org.bukkit.block.Block block = loc.getBlock();
        if (block.getType() == org.bukkit.Material.AIR && !suspect.isFlying()) {
            admin.sendMessage(ChatColor.RED + "Ghost Scanner: " + suspect.getName() + " is standing on AIR! Possible Ghost Blocks, Scaffold Desync, or Fly hack.");
        } else {
            admin.sendMessage(ChatColor.GREEN + "Ghost Scanner: Standing on " + block.getType().name() + ". Matches server data.");
        }
    }

    public void runAltsCheck(Player admin, Player suspect) {
        String suspectIp = suspect.getAddress().getAddress().getHostAddress();
        List<String> alts = new ArrayList<>();
        
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getAddress().getAddress().getHostAddress().equals(suspectIp) && !p.getUniqueId().equals(suspect.getUniqueId())) {
                alts.add(p.getName());
            }
        }
        
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
        admin.sendMessage(ChatColor.DARK_AQUA + "🕵 Alt Scanner for " + suspect.getName());
        if (alts.isEmpty()) {
            admin.sendMessage(ChatColor.GREEN + "No online alts found on this IP.");
        } else {
            admin.sendMessage(ChatColor.RED + "⚠ Found " + alts.size() + " online alt(s) on the same IP:");
            admin.sendMessage(ChatColor.GRAY + String.join(", ", alts));
        }
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
    }

    public void runClientCheck(Player admin, Player suspect) {
        // Bukkit's Player#getClientBrandName is perfect for this!
        String brand = suspect.getClientBrandName();
        if (brand == null) brand = "Unknown";
        
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
        admin.sendMessage(ChatColor.BLUE + "💻 Client Scanner for " + suspect.getName());
        admin.sendMessage(ChatColor.GRAY + "Client Brand: " + ChatColor.WHITE + brand);
        if (brand.toLowerCase().contains("meteor") || brand.toLowerCase().contains("liquidbounce") || brand.toLowerCase().contains("forge")) {
            admin.sendMessage(ChatColor.RED + "⚠ Suspicious client brand detected!");
        } else if (brand.toLowerCase().contains("vanilla")) {
            admin.sendMessage(ChatColor.YELLOW + "Client claims to be Vanilla (often spoofed).");
        }
        admin.sendMessage(ChatColor.DARK_GRAY + "--------------------------------------------------");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        cpsMonitors.remove(uuid);
        aimVisualizers.remove(uuid);
        cpsMonitors.values().removeIf(suspect -> suspect.equals(uuid));
        aimVisualizers.values().removeIf(suspect -> suspect.equals(uuid));
    }
}
