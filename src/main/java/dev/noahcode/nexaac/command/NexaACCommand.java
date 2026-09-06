package dev.noahcode.nexaac.command;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.BanList;
import org.bukkit.entity.Player;

import java.util.*;
import java.io.OutputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

public class NexaACCommand implements CommandExecutor, TabCompleter {

    private final NexaAC plugin;
    private static final String PREFIX = "&8[&c&lNexaAC&8]&r ";

    public NexaACCommand(NexaAC plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        boolean isTest = sender instanceof Player && plugin.isTestAccount((Player) sender);
        if (!sender.hasPermission("nexaac.admin") && !isTest) {
            send(sender, "&cYou don't have permission to use this command.");
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender);
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "reload" -> {
                plugin.reloadConfig();
                send(sender, "&aConfiguration reloaded successfully.");
            }

            case "violations", "vl" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac vl <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found or offline.");
                    return true;
                }
                PlayerData data = plugin.getPlayerDataManager().getData(target);
                send(sender, "&e&lViolations for &f&l" + target.getName() + "&e:");
                if (data.violations.isEmpty()) {
                    send(sender, "  &a✔ Clean — no violations.");
                } else {
                    int total = 0;
                    for (Map.Entry<String, Integer> entry : data.violations.entrySet()) {
                        int vl = entry.getValue();
                        total += vl;
                        String color = vl > 30 ? "&c" : vl > 10 ? "&e" : "&a";
                        send(sender, "  " + color + "▎ &f" + entry.getKey() + " &8→ &fVL:" + vl);
                    }
                    send(sender, "  &7Total: &f" + total);
                }
            }

            case "clear" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac clear <player> [check]");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (sender instanceof Player admin) {
                    UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                    if (claimingAdmin != null && !claimingAdmin.equals(admin.getUniqueId())) {
                        String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                        send(sender, "&cOnly " + claimerName + " can clear violations for " + target.getName() + " as they have claimed their review.");
                        return true;
                    }
                }
                PlayerData data = plugin.getPlayerDataManager().getData(target);
                if (args.length >= 3) {
                    data.resetViolations(args[2]);
                    send(sender, "&aCleared &f" + args[2] + " &aviolations for &f" + target.getName());
                } else {
                    data.clearAllViolations();
                    send(sender, "&aCleared all violations for &f" + target.getName());
                }
            }

            case "alerts", "checks" -> {
                send(sender, "&e&lActive Checks &8(&f" + plugin.getCheckManager().getCheckCount() + "&8)");
                if (sender instanceof Player player) {
                    plugin.getCheckManager().getChecks().forEach(c -> {
                        boolean enabled = c.isEnabled();
                        String statusSymbol = enabled ? "§a§l✔ " : "§c§l✘ ";
                        
                        net.md_5.bungee.api.chat.TextComponent status = new net.md_5.bungee.api.chat.TextComponent(statusSymbol);
                        status.setHoverEvent(new net.md_5.bungee.api.chat.HoverEvent(
                                net.md_5.bungee.api.chat.HoverEvent.Action.SHOW_TEXT, 
                                new net.md_5.bungee.api.chat.hover.content.Text("§eClick to toggle " + c.getCheckName() + " check")
                        ));
                        status.setClickEvent(new net.md_5.bungee.api.chat.ClickEvent(
                                net.md_5.bungee.api.chat.ClickEvent.Action.RUN_COMMAND, 
                                "/nac togglecheck " + c.getCheckName().toLowerCase()
                        ));

                        net.md_5.bungee.api.chat.TextComponent details = new net.md_5.bungee.api.chat.TextComponent("§7" + c.getCheckName() + "." + c.getCheckType() + " §8— §7" + c.getDescription());
                        
                        net.md_5.bungee.api.chat.TextComponent line = new net.md_5.bungee.api.chat.TextComponent();
                        line.addExtra(status);
                        line.addExtra(details);
                        
                        player.spigot().sendMessage(line);
                    });
                } else {
                    plugin.getCheckManager().getChecks().forEach(c ->
                            send(sender, "  " + (c.isEnabled() ? "&a✔" : "&c✘") + " &7" +
                                    c.getCheckName() + "." + c.getCheckType() + " &8— &7" + c.getDescription()));
                }
            }

            case "togglecheck" -> {
                if (args.length < 2) return true;
                String check = args[1].toLowerCase();
                String configPath = "checks." + check + ".enabled";
                boolean current = plugin.getConfig().getBoolean(configPath, true);
                plugin.getConfig().set(configPath, !current);
                plugin.saveConfig();
                send(sender, "&8[&c&lNexaAC&8] &7Toggled check &f" + check + " &7to: " + (!current ? "&aENABLED" : "&cDISABLED"));
            }

            case "approve" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac approve <player>");
                    return true;
                }
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                if (claimingAdmin != null) {
                    if (!claimingAdmin.equals(admin.getUniqueId())) {
                        String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                        send(sender, "&cOnly " + claimerName + " can manage " + target.getName() + " as they have claimed their review.");
                    } else {
                        plugin.getPunishmentManager().resolveClaim(target.getUniqueId(), admin, true);
                    }
                    return true;
                }
                if (plugin.getPunishmentManager().approvePlayer(target.getUniqueId(), admin)) {
                    send(sender, "&a✔ Approved &f" + target.getName() + "&a. Auto-ban cancelled.");
                } else {
                    send(sender, "&7No pending review for that player.");
                }
            }

            case "punish", "ban" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac punish <player>");
                    return true;
                }
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                if (claimingAdmin != null) {
                    if (!claimingAdmin.equals(admin.getUniqueId())) {
                        String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                        send(sender, "&cOnly " + claimerName + " can manage " + target.getName() + " as they have claimed their review.");
                    } else {
                        plugin.getPunishmentManager().resolveClaim(target.getUniqueId(), admin, false);
                    }
                    return true;
                }
                if (plugin.getPunishmentManager().punishPlayer(target.getUniqueId(), admin)) {
                    send(sender, "&c✘ Banned &f" + target.getName() + "&c.");
                } else {
                    send(sender, "&cCould not ban that player (offline?).");
                }
            }

            case "gui", "panel", "menu" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                plugin.getAdminGUI().openMainPanel(admin);
            }

            case "pending", "reviews" -> {
                var pending = plugin.getPunishmentManager().getPendingReviews();
                if (pending.isEmpty()) {
                    send(sender, "&a✔ No players are pending review.");
                } else {
                    send(sender, "&e&lPending Reviews &8(&f" + pending.size() + "&8)");
                    pending.forEach((uuid, check) -> {
                        Player p = Bukkit.getPlayer(uuid);
                        String name = p != null ? p.getName() : uuid.toString().substring(0, 8);
                        send(sender, "  &c⚠ &f" + name + " &8— &c" + check);
                    });
                    send(sender, "&7Use &f/nac approve <player> &7or &f/nac punish <player>");
                }
            }

            case "tp", "teleport" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac tp <player>");
                    return true;
                }
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                admin.teleport(target.getLocation());
                send(sender, "&dTeleported to &f" + target.getName());
            }

            case "watch", "strict" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac watch <player> [true/false]");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found or offline.");
                    return true;
                }
                boolean enable = true;
                if (args.length >= 3) {
                    enable = Boolean.parseBoolean(args[2]);
                }
                plugin.getHistoryAndFreezeManager().setStrictMode(target.getUniqueId(), enable);
                plugin.getLogger().info("[NexaAC] " + sender.getName() + " set strict mode for " + target.getName() + " to " + enable);
                if (enable) {
                    send(sender, "&d[NexaAC] &5Strict mode manually &aENABLED &5for &f" + target.getName() + " &8(VL weight doubled!)");
                } else {
                    send(sender, "&d[NexaAC] &5Strict mode manually &cDISABLED &5for &f" + target.getName());
                }
            }

            case "notify" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                // Toggle alerts for this admin
                if (admin.hasPermission("nexaac.alerts")) {
                    send(sender, "&7Alert notifications are controlled by the &fnexaac.alerts &7permission.");
                }
            }

            case "info" -> {
                send(sender, "");
                send(sender, "&4&l  NEXAAC &8— &7Advanced AntiCheat");
                send(sender, "&7  Version: &f" + plugin.getDescription().getVersion());
                send(sender, "&7  Active checks: &f" + plugin.getCheckManager().getCheckCount());
                send(sender, "&7  Online players: &f" + Bukkit.getOnlinePlayers().size());
                send(sender, "&7  Pending reviews: &f" + plugin.getPunishmentManager().getPendingReviews().size());
                send(sender, "&7  Admins in stealth: &f" + plugin.getAdminModeManager().getAdminsInMode().size());
                send(sender, "");
                send(sender, "&7  Detects: &fKillAura, AimBot, AutoClicker, Speed,");
                send(sender, "&7  Fly, NoFall, Scaffold, Velocity, Timer, BadPackets");
                send(sender, "");
            }

            case "admin", "adminmode", "stealth", "vanish" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                boolean entered = plugin.getAdminModeManager().toggle(admin);
                // The AdminModeManager handles all messaging
            }

            case "sc", "staffchat" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac sc <message|toggle>");
                    return true;
                }
                if (args[1].equalsIgnoreCase("toggle")) {
                    if (sender instanceof Player p) {
                        boolean enabled = plugin.getStaffChatManager().toggle(p);
                        send(sender, "&7Staff chat auto-routing is now " + (enabled ? "&aENABLED" : "&cDISABLED"));
                    }
                    return true;
                }
                String msg = String.join(" ", Arrays.copyOfRange(args, 1, args.length));
                plugin.getStaffChatManager().broadcast(sender.getName(), msg);
            }
            
            case "api", "apikey" -> {
                if (!sender.hasPermission("nexaac.owner")) {
                    send(sender, "&cOnly the owner can manage API keys.");
                    return true;
                }
                if (args.length > 1 && (args[1].equalsIgnoreCase("generate") || args[1].equalsIgnoreCase("regenerate"))) {
                    String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
                    StringBuilder sb = new StringBuilder();
                    java.security.SecureRandom rnd = new java.security.SecureRandom();
                    for (int i = 0; i < 32; i++) {
                        sb.append(chars.charAt(rnd.nextInt(chars.length())));
                    }
                    String newKey = sb.toString();
                    plugin.getConfig().set("api.key", newKey);
                    plugin.saveConfig();
                    send(sender, "&aNew secure API Key generated: &f" + newKey);
                    send(sender, "&eMake sure to update your Discord Bot config!");
                } else {
                    send(sender, "&eCurrent API Key: &f" + plugin.getConfig().getString("api.key", "NONE"));
                    send(sender, "&7Use &f/nac apikey regenerate &7to rotate/create a new one.");
                }
            }

            case "discord" -> {
                if (args.length > 1 && args[1].equalsIgnoreCase("setup")) {
                    if (!sender.hasPermission("nexaac.admin")) {
                        send(sender, "&cYou do not have permission to run this command.");
                        return true;
                    }
                    send(sender, "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
                    send(sender, "  &d&lDISCORD BOT CONNECTION SETUP");
                    send(sender, "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
                    
                    boolean apiEnabled = plugin.getConfig().getBoolean("api.enabled", true);
                    int apiPort = plugin.getConfig().getInt("api.port", 8080);
                    String apiKey = plugin.getConfig().getString("api.key", "NONE");
                    
                    send(sender, "  &7REST API Status: " + (apiEnabled ? "&aENABLED" : "&cDISABLED"));
                    send(sender, "  &7Port: &f" + apiPort);
                    send(sender, "  &7API Key: &d" + apiKey);
                    send(sender, "  &7API URL: &ehttp://YOUR_SERVER_IP:" + apiPort);
                    send(sender, "");
                    send(sender, "  &7To connect your Discord bot:");
                    send(sender, "  &f1. Configure your bot with the API URL and API Key.");
                    send(sender, "  &f2. Pass the key in the &eAuthorization: Bearer <key> &7header.");
                    send(sender, "  &f3. See &fdocs/DISCORD_BOT_SETUP.md &7for examples.");
                    send(sender, "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━");
                } else {
                    send(sender, "&cUsage: /nac discord setup");
                }
            }

            case "freeze" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac freeze <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (plugin.getHistoryAndFreezeManager().freezePlayer(target)) {
                    send(sender, "&aFrozen &f" + target.getName() + " &asuccessfully.");
                    // Auto-enter admin mode for the screensharing admin
                    if (sender instanceof Player admin) {
                        if (!plugin.getAdminModeManager().isInAdminMode(admin)) {
                            plugin.getAdminModeManager().toggle(admin);
                            send(admin, "&7Automatically entered &dAdmin Mode &7(Vanish & Creative) for the screenshare.");
                        }
                    }
                } else {
                    send(sender, "&cPlayer is already frozen.");
                }
            }

            case "unfreeze" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac unfreeze <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (plugin.getHistoryAndFreezeManager().unfreezePlayer(target)) {
                    send(sender, "&aUnfrozen &f" + target.getName() + " &asuccessfully.");
                } else {
                    send(sender, "&cPlayer is not frozen.");
                }
            }

            case "replay" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cOnly players can use replay.");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac replay <player|stop>");
                    return true;
                }
                if (args[1].equalsIgnoreCase("stop")) {
                    plugin.getReplayManager().stopReplay(admin);
                } else {
                    Player target = Bukkit.getPlayer(args[1]);
                    if (target == null) {
                        send(sender, "&cPlayer not found or offline.");
                        return true;
                    }
                    plugin.getReplayManager().startReplay(admin, target.getUniqueId());
                }
            }
            
            case "frozen" -> {
                Set<UUID> frozen = plugin.getHistoryAndFreezeManager().getFrozenPlayers().keySet();
                if (frozen.isEmpty()) {
                    send(sender, "&aNo players are currently frozen.");
                } else {
                    send(sender, "&b&lFrozen Players &8(&f" + frozen.size() + "&8):");
                    for (UUID uuid : frozen) {
                        Player p = Bukkit.getPlayer(uuid);
                        String name = p != null ? p.getName() : uuid.toString();
                        send(sender, "  &b❄ &f" + name);
                    }
                }
            }
            
            case "frzchat", "freezetalk" -> {
                if (args.length < 3) {
                    send(sender, "&cUsage: /nac frzchat <player> <message>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (!plugin.getHistoryAndFreezeManager().isFrozen(target.getUniqueId())) {
                    send(sender, "&cThat player is not frozen.");
                    return true;
                }
                String msg = String.join(" ", Arrays.copyOfRange(args, 2, args.length));
                target.sendMessage("§8[§b❄ Freeze Chat§8] §c" + sender.getName() + ": §f" + msg);
                sender.sendMessage("§8[§b❄ Freeze Chat§8] §7To " + target.getName() + ": §f" + msg);
            }

            case "unban", "pardon" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac unban <player>");
                    return true;
                }
                String targetName = args[1];
                if (plugin.getHistoryAndFreezeManager().unbanPlayer(targetName)) {
                    send(sender, "&aPardoned &f" + targetName + " &asuccessfully.");
                } else {
                    send(sender, "&cThat player is not currently banned.");
                }
            }

            case "trap", "box" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac trap <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (plugin.getTrapManager().toggleTrap(target)) {
                    send(sender, "&aTrapped &f" + target.getName() + " &asuccessfully in an unbreakable box.");
                } else {
                    send(sender, "&eRemoved trap for &f" + target.getName() + "&e.");
                }
            }

            case "forgive" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac forgive <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                if (sender instanceof Player admin) {
                    UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                    if (claimingAdmin != null && !claimingAdmin.equals(admin.getUniqueId())) {
                        String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                        send(sender, "&cOnly " + claimerName + " can forgive " + target.getName() + " as they have claimed their review.");
                        return true;
                    }
                }
                plugin.getHistoryAndFreezeManager().forgivePlayer(target.getUniqueId());
                PlayerData targetData = plugin.getPlayerDataManager().getData(target);
                if (targetData != null) {
                    targetData.clearAllViolations();
                }
                send(sender, "&a✔ Forgave &f" + target.getName() + " &aand deactivated strict mode.");
                target.sendMessage(ChatColor.translateAlternateColorCodes('&', "&8[&d&lNexaAC&8] &aYou have been forgiven by an admin. Your reputation has been fully restored!"));
            }

            case "api-unban" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac api-unban <player>");
                    return true;
                }
                String targetName = args[1];
                if (plugin.getHistoryAndFreezeManager().unbanPlayer(targetName)) {
                    sender.sendMessage("API_SUCCESS: Player " + targetName + " unbanned.");
                } else {
                    sender.sendMessage("API_ERROR: Player " + targetName + " was not banned.");
                }
            }

            case "testtrigger" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac testtrigger <player>");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                plugin.getCheckManager().triggerBot.deploySuspicion(target);
                send(sender, "&aDeployed invisible triggerbot honeypots around &f" + target.getName() + " &afor 5 seconds. Admins will see red dust outline markers around them!");
            }

            case "owner" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command can only be executed by a player.");
                    return true;
                }
                if (!admin.hasPermission("nexaac.owner")) {
                    send(admin, "&cOnly the server owner can access this panel.");
                    return true;
                }
                plugin.getAdminGUI().openOwnerPanel(admin);
            }

            case "vpn" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac vpn <on/off/whitelist>");
                    return true;
                }
                String sub = args[1].toLowerCase();
                if (sub.equals("on")) {
                    plugin.getConfig().set("vpn.enabled", true);
                    plugin.saveConfig();
                    send(sender, "&aVPN Blocker has been enabled!");
                } else if (sub.equals("off")) {
                    plugin.getConfig().set("vpn.enabled", false);
                    plugin.saveConfig();
                    send(sender, "&cVPN Blocker has been disabled!");
                } else if (sub.equals("whitelist")) {
                    if (args.length < 4) {
                        send(sender, "&cUsage: /nac vpn whitelist <add/remove> <player>");
                        return true;
                    }
                    String action = args[2].toLowerCase();
                    String targetName = args[3].toLowerCase();
                    if (action.equals("add")) {
                        plugin.getHistoryAndFreezeManager().addVpnBypass(targetName);
                        send(sender, "&aAdded &f" + targetName + " &ato the VPN bypass whitelist.");
                    } else if (action.equals("remove")) {
                        plugin.getHistoryAndFreezeManager().removeVpnBypass(targetName);
                        send(sender, "&cRemoved &f" + targetName + " &cfrom the VPN bypass whitelist.");
                    }
                } else {
                    send(sender, "&cUsage: /nac vpn <on/off/whitelist>");
                }
            }

            case "cps" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac cps <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().toggleCpsMonitor((Player) sender, target);
            }
            case "aim" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac aim <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().toggleAimVisualizer((Player) sender, target);
            }
            case "xray" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac xray <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runXrayCheck((Player) sender, target);
            }
            case "inv" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac inv <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().openInventorySpy((Player) sender, target);
            }
            case "ping" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac ping <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runPingMonitor((Player) sender, target);
            }
            case "history" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac history <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runHistoryCheck((Player) sender, target);
            }
            case "freecam" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac freecam <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runFreecamCheck((Player) sender, target);
            }
            case "fakeentity" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac fakeentity <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().spawnFakeEntity((Player) sender, target);
            }
            case "ghost" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac ghost <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runGhostBlockScan((Player) sender, target);
            }
            case "alts" -> {
                if (args.length < 2) { send(sender, "&cUsage: /nac alts <player>"); return true; }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) { send(sender, "&cPlayer not found."); return true; }
                plugin.getAdminToolManager().runAltsCheck((Player) sender, target);
            }
            case "claim", "clim", "clm" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac claim <player>");
                    return true;
                }
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                Player target = Bukkit.getPlayer(args[1]);
                if (target == null) {
                    send(sender, "&cPlayer not found.");
                    return true;
                }
                UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                if (claimingAdmin != null) {
                    String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                    send(sender, "&cThis player has already been claimed by " + claimerName + ".");
                    return true;
                }
                if (plugin.getPunishmentManager().claimPlayer(target.getUniqueId(), admin)) {
                    send(sender, "&a✔ You have successfully claimed the review for &f" + target.getName() + "&a. Auto-ban timer stopped.");
                } else {
                    send(sender, "&7This player does not have a pending review.");
                }
            }

            case "review", "done" -> {
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac done <player> <approve/ban> or /nac review done <player> <approve/ban>");
                    return true;
                }
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                
                String suspectName;
                String decision;
                
                if (args[0].equalsIgnoreCase("review")) {
                    if (args.length < 4 || !args[1].equalsIgnoreCase("done")) {
                        send(sender, "&cUsage: /nac review done <player> <approve/ban>");
                        return true;
                    }
                    suspectName = args[2];
                    decision = args[3].toLowerCase();
                } else {
                    if (args.length < 3) {
                        send(sender, "&cUsage: /nac done <player> <approve/ban>");
                        return true;
                    }
                    suspectName = args[1];
                    decision = args[2].toLowerCase();
                }
                
                Player target = Bukkit.getPlayer(suspectName);
                UUID targetUuid = target != null ? target.getUniqueId() : Bukkit.getOfflinePlayer(suspectName).getUniqueId();
                
                UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(targetUuid);
                if (claimingAdmin == null) {
                    send(sender, "&cThis player has not been claimed for review. Use /nac claim <player> first.");
                    return true;
                }
                
                if (!claimingAdmin.equals(admin.getUniqueId())) {
                    String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                    send(sender, "&cOnly " + claimerName + " can resolve this review.");
                    return true;
                }
                
                boolean approve = decision.startsWith("app") || decision.equalsIgnoreCase("yes") || decision.equalsIgnoreCase("pass");
                boolean ban = decision.startsWith("ban") || decision.equalsIgnoreCase("no") || decision.equalsIgnoreCase("fail");
                
                if (!approve && !ban) {
                    send(sender, "&cInvalid decision. Use 'approve' or 'ban'.");
                    return true;
                }
                
                plugin.getPunishmentManager().resolveClaim(targetUuid, admin, approve);
            }

            case "replay" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac replay <player|flagId> OR /nac replay <pause/resume/seek/speed>");
                    return true;
                }
                String sub = args[1].toLowerCase();
                if (sub.equals("pause")) {
                    var session = plugin.getReplayManager().getPlaybackSession(admin);
                    if (session != null) session.pause();
                    else send(sender, "&cNo active replay session.");
                } else if (sub.equals("resume") || sub.equals("play")) {
                    var session = plugin.getReplayManager().getPlaybackSession(admin);
                    if (session != null) session.resume();
                    else send(sender, "&cNo active replay session.");
                } else if (sub.equals("seek")) {
                    if (args.length < 3) {
                        send(sender, "&cUsage: /nac replay seek <seconds>");
                        return true;
                    }
                    try {
                        int secs = Integer.parseInt(args[2]);
                        var session = plugin.getReplayManager().getPlaybackSession(admin);
                        if (session != null) session.seek(secs);
                        else send(sender, "&cNo active replay session.");
                    } catch (NumberFormatException e) {
                        send(sender, "&cInvalid seconds value.");
                    }
                } else if (sub.equals("speed")) {
                    if (args.length < 3) {
                        send(sender, "&cUsage: /nac replay speed <multiplier>");
                        return true;
                    }
                    try {
                        double mult = Double.parseDouble(args[2]);
                        var session = plugin.getReplayManager().getPlaybackSession(admin);
                        if (session != null) session.setSpeed(mult);
                        else send(sender, "&cNo active replay session.");
                    } catch (NumberFormatException e) {
                        send(sender, "&cInvalid speed multiplier.");
                    }
                } else if (sub.equals("stop")) {
                    plugin.getReplayManager().stopPlayback(admin);
                    send(sender, "&aReplay stopped.");
                } else {
                    plugin.getReplayManager().startPlayback(admin, args[1]);
                }
            }

            case "auth" -> {
                if (!(sender instanceof Player admin)) {
                    send(sender, "&cThis command must be run by a player.");
                    return true;
                }
                if (args.length < 2) {
                    send(sender, "&cUsage: /nac auth <code>");
                    return true;
                }
                String code = args[1].trim();
                if (code.length() < 3 || code.length() > 10) {
                    send(sender, "&cInvalid verification code length.");
                    return true;
                }
                
                send(sender, "&eVerifying auth code with the dashboard backend...");
                Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                    try {
                        String secret = plugin.getConfig().getString("api.dashboard-secret", "");
                        String baseUrl = plugin.getConfig().getString("api.dashboard-url", "");
                        if (secret.isEmpty() || baseUrl.isEmpty() || secret.contains("CHANGE_ME")) {
                            Bukkit.getScheduler().runTask(plugin, () -> 
                                send(admin, "&cDashboard integration is not fully configured (secret/url missing).")
                            );
                            return;
                        }
                        
                        java.net.URL url = new java.net.URL(baseUrl + "/api/verify-code");
                        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("POST");
                        conn.setRequestProperty("Content-Type", "application/json");
                        conn.setRequestProperty("X-Dashboard-Secret", secret);
                        conn.setDoOutput(true);
                        conn.setConnectTimeout(5000);
                        conn.setReadTimeout(5000);
                        
                        JsonObject json = new JsonObject();
                        json.addProperty("code", code);
                        json.addProperty("uuid", admin.getUniqueId().toString());
                        json.addProperty("name", admin.getName());
                        
                        try (OutputStream os = conn.getOutputStream()) {
                            os.write(json.toString().getBytes(StandardCharsets.UTF_8));
                        }
                        
                        int status = conn.getResponseCode();
                        if (status == 200) {
                            Bukkit.getScheduler().runTask(plugin, () -> 
                                send(admin, "&a✔ Account linked successfully to dashboard!")
                            );
                        } else {
                            try (InputStreamReader r = new InputStreamReader(conn.getErrorStream() != null ? conn.getErrorStream() : conn.getInputStream())) {
                                JsonObject errorJson = JsonParser.parseReader(r).getAsJsonObject();
                                String msg = errorJson.has("error") ? errorJson.get("error").getAsString() : "Invalid or expired code.";
                                Bukkit.getScheduler().runTask(plugin, () -> 
                                    send(admin, "&cVerification failed: " + msg)
                                );
                            }
                        }
                    } catch (Exception e) {
                        Bukkit.getScheduler().runTask(plugin, () -> 
                            send(admin, "&cError connecting to dashboard backend: " + e.getMessage())
                        );
                    }
                });
            }

            default -> sendHelp(sender);
        }
        return true;
    }

    private void sendHelp(CommandSender sender) {
        send(sender, "");
        send(sender, "&4&l  NEXAAC COMMANDS");
        send(sender, "");
        send(sender, "  &c/nac gui &8— &7Open the admin control panel");
        send(sender, "  &c/nac xray <player> &8— &7Analyze mining ratios");
        send(sender, "  &c/nac cps <player> &8— &7Live CPS monitor");
        send(sender, "  &c/nac aim <player> &8— &7Visualizes player look vector");
        send(sender, "  &c/nac ping <player> &8— &7Analyze network latency");
        send(sender, "  &c/nac history <player> &8— &7View ban history and VL");
        send(sender, "  &c/nac inv <player> &8— &7Silent inventory spy");
        send(sender, "  &c/nac freecam <player> &8— &7Check line of sight through walls");
        send(sender, "  &c/nac fakeentity <player> &8— &7Spawn invis bot to test aura");
        send(sender, "  &c/nac ghost <player> &8— &7Scan for ghost blocks/scaffold");
        send(sender, "  &c/nac alts <player> &8— &7Scan for same-IP alt accounts");
        send(sender, "  &c/nac client <player> &8— &7Check client brand (Forge/Meteor)");
        send(sender, "  &c/nac admin &8— &7Toggle stealth admin mode (vanish + creative)");
        send(sender, "  &c/nac freeze <player> &8— &7Freeze a player in place");
        send(sender, "  &c/nac unfreeze <player> &8— &7Release a frozen player");
        send(sender, "  &c/nac frozen &8— &7List all frozen players");
        send(sender, "  &c/nac frzchat <player> <msg> &8— &7Talk to a frozen player");
        send(sender, "  &c/nac unban <player> &8— &7Pardon a banned player");
        send(sender, "  &c/nac forgive <player> &8— &7Clear strict mode & reset history");
        send(sender, "  &c/nac vl <player> &8— &7View player violations");
        send(sender, "  &c/nac clear <player> &8— &7Clear violations");
        send(sender, "  &c/nac approve <player> &8— &7Dismiss review, cancel auto-ban");
        send(sender, "  &c/nac punish <player> &8— &7Manually ban player");
        send(sender, "  &c/nac pending &8— &7View pending admin reviews");
        send(sender, "  &c/nac claim <player> &8— &7Claim a pending ban review");
        send(sender, "  &c/nac done <player> <approve/ban> &8— &7Resolve claimed review");
        send(sender, "  &c/nac tp <player> &8— &7Teleport to a player");
        send(sender, "  &c/nac trap <player> &8— &7Trap a player in an unbreakable box");
        send(sender, "  &c/nac testtrigger <player> &8— &7Run triggerbot test manually");
        send(sender, "  &c/nac checks &8— &7List all active checks");
        send(sender, "  &c/nac reload &8— &7Reload configuration");
        send(sender, "  &c/nac info &8— &7Plugin information");
        send(sender, "");
    }

    private void send(CommandSender sender, String msg) {
        sender.sendMessage(ChatColor.translateAlternateColorCodes('&', PREFIX + msg));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> subs = Arrays.asList("gui", "admin", "freeze", "unfreeze", "frozen", "frzchat", "freezetalk", "unban", "pardon", "forgive",
                    "vl", "clear", "approve", "punish", "pending", "claim", "clm", "clim", "review", "done", "tp", "trap", "box", "testtrigger", "checks", "reload", "info", "sc", "staffchat", "owner", "vpn",
                    "cps", "aim", "xray", "inv", "ping", "history", "freecam", "fakeentity", "ghost", "alts", "client", "watch", "strict");
            return subs.stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase()))
                    .collect(java.util.stream.Collectors.toList());
        }
        if (args.length == 2) {
            String sub = args[0].toLowerCase();
            if (sub.equals("vpn")) {
                return Arrays.asList("on", "off", "whitelist").stream()
                        .filter(s -> s.startsWith(args[1].toLowerCase()))
                        .collect(java.util.stream.Collectors.toList());
            }
            if (Arrays.asList("vl", "clear", "approve", "punish", "ban", "tp", "testtrigger", "freeze", "unfreeze", "frzchat", "freezetalk", "unban", "pardon", "trap", "box", "api-unban", 
                              "cps", "aim", "xray", "inv", "ping", "history", "freecam", "fakeentity", "ghost", "alts", "client", "watch", "strict").contains(sub)) {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) {
                        names.add(p.getName());
                    }
                }
                if (sub.equals("unban") || sub.equals("pardon")) {
                    for (org.bukkit.BanEntry<?> entry : Bukkit.getBanList(BanList.Type.NAME).getEntries()) {
                        String name = entry.getTarget();
                        if (name.toLowerCase().startsWith(args[1].toLowerCase()) && !names.contains(name)) {
                            names.add(name);
                        }
                    }
                }
                return names;
            }
        }
        if (args.length == 3 && (args[0].equalsIgnoreCase("watch") || args[0].equalsIgnoreCase("strict"))) {
            return Arrays.asList("true", "false").stream()
                    .filter(s -> s.startsWith(args[2].toLowerCase()))
                    .collect(java.util.stream.Collectors.toList());
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("vpn") && args[1].equalsIgnoreCase("whitelist")) {
            return Arrays.asList("add", "remove").stream()
                    .filter(s -> s.startsWith(args[2].toLowerCase()))
                    .collect(java.util.stream.Collectors.toList());
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("vpn") && args[1].equalsIgnoreCase("whitelist")) {
            if (args[2].equalsIgnoreCase("remove")) {
                return plugin.getHistoryAndFreezeManager().getVpnBypassList().stream()
                        .filter(s -> s.startsWith(args[3].toLowerCase()))
                        .collect(java.util.stream.Collectors.toList());
            } else {
                List<String> names = new ArrayList<>();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase().startsWith(args[3].toLowerCase())) {
                        names.add(p.getName());
                    }
                }
                return names;
            }
        }
        return Collections.emptyList();
    }
}
