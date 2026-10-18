package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.entity.ArmorStand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

/**
 * Handles violation tracking, admin review alerts with timed auto-ban,
 * configurable broadcast messages, and punishment execution.
 * Every message, timer, and sound is pulled from config.yml.
 */
public class PunishmentManager implements Listener {

    private final NexaAC plugin;

    // Players under admin review — UUID -> scheduled auto-ban task ID
    private final Map<UUID, Integer> pendingReviews = new ConcurrentHashMap<>();
    // Track the check that triggered review
    private final Map<UUID, String> pendingCheckReasons = new ConcurrentHashMap<>();

    // Claim system
    private final Map<UUID, UUID> claimedSuspects = new ConcurrentHashMap<>();
    private final Map<UUID, String> claimedCheckReasons = new ConcurrentHashMap<>();

    // Players undergoing the Judgment Strike ban animation — UUID -> current animation target Location
    private final Map<UUID, Location> activeAnimations = new ConcurrentHashMap<>();
    // Review states persisted across non-disconnect quits
    private final Map<UUID, String> deferredReviews = new ConcurrentHashMap<>();

    public PunishmentManager(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public boolean isUndergoingBanAnimation(UUID uuid) {
        return activeAnimations.containsKey(uuid);
    }

    public Location getAnimationLocation(UUID uuid) {
        return activeAnimations.get(uuid);
    }

    public void handleViolation(Player player, PlayerData data, String check, String type, int vl, String detail) {
        String fullCheck = check + "." + type;
        String prefix = color(plugin.getConfig().getString("prefix", "&8[&c&lNexaAC&8]&r"));
        int totalVL = data.getTotalViolations();
        boolean useTotalVlForAutoPunishment = plugin.getConfig().getBoolean("punishments.use-total-vl", false);
        boolean statisticalReviewOnly = isStatisticalReviewOnlyCheck(fullCheck);

        // Log to console
        if (plugin.getConfig().getBoolean("alerts.log-to-console", true)) {
            plugin.getLogger().warning("[FLAG] " + player.getName() + " | " + fullCheck +
                    " VL:" + vl + " (Total:" + totalVL + ") | " + detail);
        }

        // Broadcast to staff
        int broadcastThreshold = plugin.getConfig().getInt("alerts.broadcast-threshold", 5);
        if (vl >= broadcastThreshold || (totalVL > 0 && totalVL % 10 == 0)) {
            String alertFormat = plugin.getConfig().getString("alerts.format",
                    "&e{player} &7flagged &c{check} &8[&fVL:{vl}&8] &7{detail}");
            String alertMsg = prefix + " " + alertFormat
                    .replace("{player}", player.getName())
                    .replace("{check}", fullCheck)
                    .replace("{vl}", String.valueOf(vl) + " | Total:" + totalVL)
                    .replace("{detail}", detail);

            UUID claimingAdminUuid = claimedSuspects.get(player.getUniqueId());
            if (claimingAdminUuid != null) {
                Player admin = Bukkit.getPlayer(claimingAdminUuid);
                if (admin != null && admin.isOnline() && admin.hasPermission("nexaac.alerts")) {
                    admin.sendMessage(color(alertMsg));
                }
            } else {
                for (Player staff : Bukkit.getOnlinePlayers()) {
                    if (staff.hasPermission("nexaac.alerts")) {
                        staff.sendMessage(color(alertMsg));
                    }
                }
            }
            plugin.sendDiscordWebhook("⚠️ **[ALERT]** " + org.bukkit.ChatColor.stripColor(color(alertMsg)));
        }

        // --- WARN ---
        if (plugin.getConfig().getBoolean("punishments.warn.enabled", true)) {
            int warnThreshold = plugin.getConfig().getInt("punishments.warn.threshold", 15);
            if (vl == warnThreshold || totalVL == warnThreshold) {
                String warnMsg = plugin.getConfig().getString("punishments.warn.message",
                        "&eWarning: &7Suspicious behavior detected. Play fairly!");
                player.sendMessage(color(prefix + " " + warnMsg));
            }
        }

        // --- ADMIN REVIEW ---
        if (plugin.getConfig().getBoolean("punishments.admin-review.enabled", true)) {
            int reviewThreshold = plugin.getConfig().getInt("punishments.admin-review.threshold", 35);
            boolean exceedsReview = vl >= reviewThreshold || (useTotalVlForAutoPunishment && totalVL >= reviewThreshold);
            if (exceedsReview && !pendingReviews.containsKey(player.getUniqueId())) {
                startAdminReview(player, data, fullCheck + " (Total VL: " + totalVL + ")", Math.max(vl, totalVL));
            }
        }

        if (statisticalReviewOnly) {
            return;
        }

        // --- INSTANT BAN ---
        if (plugin.getConfig().getBoolean("punishments.ban.enabled", true)) {
            // If staff are online, NEVER instant auto-ban! Always use Admin Review instead.
            if (!isStaffOnline()) {
                int banThreshold = plugin.getConfig().getInt("punishments.ban.threshold", 80);
                if (!isHighlyReliableCheck(fullCheck)) {
                    banThreshold = 150;
                }
                boolean exceedsBan = vl >= banThreshold || (useTotalVlForAutoPunishment && totalVL >= banThreshold);
                if (exceedsBan) {
                    String duration = plugin.getConfig().getString("punishments.ban.duration", "30d");
                    executeBan(player, fullCheck + " (Total VL)", duration, "NexaAC AutoBan");
                    cancelPendingReview(player.getUniqueId());
                    return; // stop execution after ban
                }
            } else {
                // Staff are online! If they would have been auto-banned, make sure they are in Admin Review
                int reviewThreshold = plugin.getConfig().getInt("punishments.admin-review.threshold", 35);
                boolean exceedsReview = vl >= reviewThreshold || (useTotalVlForAutoPunishment && totalVL >= reviewThreshold);
                if (exceedsReview && !pendingReviews.containsKey(player.getUniqueId())) {
                    startAdminReview(player, data, fullCheck + " (Staff Online Bypass)", Math.max(vl, totalVL));
                }
            }
        }

        // --- KICK ---
        if (plugin.getConfig().getBoolean("punishments.kick.enabled", true)) {
            int kickThreshold = plugin.getConfig().getInt("punishments.kick.threshold", 50);
            boolean exceedsKick = vl >= kickThreshold || (useTotalVlForAutoPunishment && totalVL >= kickThreshold);
            if (exceedsKick) {
                // Save history snapshot before kicking/clearing so bot/API can retrieve violations
                try {
                    plugin.getBanHistoryManager().saveSnapshot(player, data, fullCheck, "NexaAC Kick", "Kick");
                } catch (Exception ignored) {}

                if (hasPendingReview(player.getUniqueId())) {
                    // If staff are online, do NOT escalate to ban! Let the timer run or let admins decide.
                    if (!isStaffOnline()) {
                        String duration = plugin.getConfig().getString("punishments.admin-review.auto-ban-duration", "7d");
                        executeBan(player, fullCheck, duration, "NexaAC AutoBan (Review Escalated)");
                    } else {
                        // Staff are online, just kick the player instead of banning
                        String kickMsg = color(plugin.getConfig().getString("punishments.kick.message",
                                "&cKicked by NexaAC."));
                        broadcastKick(player);
                        Bukkit.getScheduler().runTask(plugin, () -> player.kickPlayer(kickMsg));
                    }
                } else {
                    String kickMsg = color(plugin.getConfig().getString("punishments.kick.message",
                            "&cKicked by NexaAC."));
                    broadcastKick(player);
                    Bukkit.getScheduler().runTask(plugin, () -> player.kickPlayer(kickMsg));
                }
                cancelPendingReview(player.getUniqueId());
            }
        }
    }

    public boolean isStaffOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("nexaac.alerts") || p.hasPermission("nexaac.admin")) {
                return true;
            }
        }
        return false;
    }

    private void startAdminReview(Player suspect, PlayerData data, String check, int vl) {
        int reviewSeconds = plugin.getConfig().getInt("punishments.admin-review.review-time", 60);
        String autoBanDuration = plugin.getConfig().getString("punishments.admin-review.auto-ban-duration", "7d");

        String flagId = "";
        if (plugin.getReplayManager() != null) {
            flagId = plugin.getReplayManager().saveReplay(suspect, check, vl);
        }

        pendingCheckReasons.put(suspect.getUniqueId(), check);

        // Build alert from config
        String header = color(plugin.getConfig().getString("punishments.admin-review.alert-header",
                "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
        String title = color(plugin.getConfig().getString("punishments.admin-review.alert-title",
                "  &4&l⚠ NEXAAC REVIEW REQUIRED"));
        String playerLine = color(plugin.getConfig().getString("punishments.admin-review.alert-player",
                "  &7Player: &f&l{player}").replace("{player}", suspect.getName()));
        String checkLine = color(plugin.getConfig().getString("punishments.admin-review.alert-check",
                "  &7Check: &c{check} &8[VL:{vl}]")
                .replace("{check}", check).replace("{vl}", String.valueOf(vl)));
        String timerLine = color(plugin.getConfig().getString("punishments.admin-review.alert-timer",
                "  &7Auto-ban in: &e{time}s &7if no action taken")
                .replace("{time}", String.valueOf(reviewSeconds)));
        String approveLine = color(plugin.getConfig().getString("punishments.admin-review.alert-approve",
                "  &aUse: &f/nac approve {player} &7to dismiss")
                .replace("{player}", suspect.getName()));
        String punishLine = color(plugin.getConfig().getString("punishments.admin-review.alert-punish",
                "  &cUse: &f/nac punish {player} &7to ban now")
                .replace("{player}", suspect.getName()));
        String footer = color(plugin.getConfig().getString("punishments.admin-review.alert-footer",
                "&8&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));

        // Alert sound from config
        Sound alertSound;
        try {
            alertSound = Sound.valueOf(plugin.getConfig().getString("punishments.admin-review.alert-sound",
                    "BLOCK_NOTE_BLOCK_PLING"));
        } catch (Exception e) {
            alertSound = Sound.BLOCK_NOTE_BLOCK_PLING;
        }
        float alertVol = (float) plugin.getConfig().getDouble("punishments.admin-review.alert-volume", 1.0);
        float alertPitch = (float) plugin.getConfig().getDouble("punishments.admin-review.alert-pitch", 2.0);

        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("nexaac.admin")) {
                staff.sendMessage("");
                staff.sendMessage(header);
                staff.sendMessage(title);
                staff.sendMessage(playerLine);
                staff.sendMessage(checkLine);
                if (!flagId.isEmpty()) {
                    staff.sendMessage(color("  &7Replay ID: &b" + flagId));
                }
                staff.sendMessage(timerLine);
                staff.sendMessage(approveLine);
                staff.sendMessage(punishLine);
                staff.sendMessage(footer);
                staff.sendMessage("");
                staff.playSound(staff.getLocation(), alertSound, alertVol, alertPitch);
            }
        }
        plugin.sendDiscordWebhook("🚨 **NexaAC Review Required** 🚨\n" +
                "👤 **Player:** `" + suspect.getName() + "`\n" +
                "⚙️ **Check:** `" + check + "` [VL: " + vl + "]\n" +
                "⏳ **Timer:** Auto-ban in `" + reviewSeconds + "s` if no action taken.");

        // Reminder config
        List<Integer> reminderTimes = plugin.getConfig().getIntegerList("punishments.admin-review.reminder-seconds");
        if (reminderTimes.isEmpty()) reminderTimes = Arrays.asList(30, 10, 5);
        String reminderFormat = plugin.getConfig().getString("punishments.admin-review.reminder-message",
                "&c⏰ &f{player} &7auto-ban in &e{time}s &7| &f/nac approve {player}");
        Sound reminderSound;
        try {
            reminderSound = Sound.valueOf(plugin.getConfig().getString("punishments.admin-review.reminder-sound",
                    "BLOCK_NOTE_BLOCK_PLING"));
        } catch (Exception e) {
            reminderSound = Sound.BLOCK_NOTE_BLOCK_PLING;
        }
        float remVol = (float) plugin.getConfig().getDouble("punishments.admin-review.reminder-volume", 1.0);
        float remPitch = (float) plugin.getConfig().getDouble("punishments.admin-review.reminder-pitch", 1.5);

        final List<Integer> finalReminderTimes = reminderTimes;
        final Sound finalReminderSound = reminderSound;

        // Schedule countdown
        int taskId = new BukkitRunnable() {
            int countdown = reviewSeconds;

            @Override
            public void run() {
                if (!pendingReviews.containsKey(suspect.getUniqueId())) {
                    cancel();
                    return;
                }

                Player target = Bukkit.getPlayer(suspect.getUniqueId());
                
                boolean staffOnline = false;
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.hasPermission("nexaac.admin") || p.hasPermission("nexaac.alerts")) {
                        staffOnline = true;
                        break;
                    }
                }

                if (target == null || !target.isOnline()) {
                    deferredReviews.put(suspect.getUniqueId(), check);
                    pendingReviews.remove(suspect.getUniqueId());
                    pendingCheckReasons.remove(suspect.getUniqueId());
                    cancel();
                    return;
                }

                if (finalReminderTimes.contains(countdown)) {
                    String prefix = color(plugin.getConfig().getString("prefix", "&8[&c&lNexaAC&8]&r"));
                    String msg = color(prefix + " " + reminderFormat
                            .replace("{player}", target.getName())
                            .replace("{time}", String.valueOf(countdown)));
                    for (Player staff : Bukkit.getOnlinePlayers()) {
                        if (staff.hasPermission("nexaac.admin")) {
                            staff.sendMessage(msg);
                            staff.playSound(staff.getLocation(), finalReminderSound, remVol, remPitch);
                        }
                    }
                }

                countdown--;
                if (countdown <= 0) {
                    if (!staffOnline) {
                        // Disconnect instead of hard-ban since no staff were online to verify
                        target.kickPlayer(color("&c&lNexaAC Review Alert\n&7Suspicious activity flagged: &e" + check + "\n&7Since no admins are online to verify, you have been disconnected.\n&7Please contact server support."));
                        plugin.getLogger().warning("[NexaAC] Suspect " + target.getName() + " was kicked because no admins were online to review the auto-ban alert: " + check);
                    } else {
                        executeBan(target, check, autoBanDuration, "NexaAC AutoBan (no admin response)");
                    }
                    pendingReviews.remove(suspect.getUniqueId());
                    pendingCheckReasons.remove(suspect.getUniqueId());
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 20L).getTaskId();

        pendingReviews.put(suspect.getUniqueId(), taskId);
    }

    public boolean approvePlayer(UUID uuid, Player admin) {
        if (!pendingReviews.containsKey(uuid)) return false;
        cancelPendingReview(uuid);

        Player target = Bukkit.getPlayer(uuid);
        String name = target != null ? target.getName() : uuid.toString().substring(0, 8);

        if (target != null) {
            PlayerData data = plugin.getPlayerDataManager().getData(target);
            data.clearAllViolations();
        }

        String prefix = color(plugin.getConfig().getString("prefix", "&8[&c&lNexaAC&8]&r"));
        for (Player staff : Bukkit.getOnlinePlayers()) {
            if (staff.hasPermission("nexaac.admin")) {
                staff.sendMessage(color(prefix + " &a✔ &f" + name + " &7was approved by &f" + admin.getName()));
            }
        }
        return true;
    }

    public boolean punishPlayer(UUID uuid, Player admin) {
        Player target = Bukkit.getPlayer(uuid);
        if (target == null) return false;

        String check = pendingCheckReasons.getOrDefault(uuid, "Manual Ban");
        cancelPendingReview(uuid);

        executeBan(target, check,
                plugin.getConfig().getString("punishments.admin-review.auto-ban-duration", "7d"),
                "Banned by " + admin.getName());
        return true;
    }

    public void executeBan(Player target, String check, String duration, String bannedBy) {
        // Save ban history snapshot for Discord bot lookups
        try {
            PlayerData banData = plugin.getPlayerDataManager().getData(target);
            if (banData != null) {
                plugin.getBanHistoryManager().saveSnapshot(target, banData, check, bannedBy, duration);
            }
        } catch (Exception ignored) {}

        String playerName = target.getName();

        // Increment past bans count
        plugin.getHistoryAndFreezeManager().incrementBanCount(target.getUniqueId());

        // Cancel active auctions in Nexa via Reflection to avoid circular dependency
        try {
            org.bukkit.plugin.Plugin nexaPlugin = org.bukkit.Bukkit.getPluginManager().getPlugin("Nexa");
            if (nexaPlugin != null && nexaPlugin.isEnabled()) {
                java.lang.reflect.Method getInstanceMethod = nexaPlugin.getClass().getMethod("getInstance");
                Object nexaInstance = getInstanceMethod.invoke(null);
                
                java.lang.reflect.Method getAuctionManagerMethod = nexaInstance.getClass().getMethod("getAuctionManager");
                Object auctionManager = getAuctionManagerMethod.invoke(nexaInstance);
                
                java.lang.reflect.Method getListingsMethod = auctionManager.getClass().getMethod("getListings");
                java.util.Collection<?> listings = (java.util.Collection<?>) getListingsMethod.invoke(auctionManager);
                
                java.util.List<java.util.UUID> toCancel = new java.util.ArrayList<>();
                for (Object listing : listings) {
                    java.lang.reflect.Method getSellerUuidMethod = listing.getClass().getMethod("getSellerUuid");
                    java.util.UUID sellerUuid = (java.util.UUID) getSellerUuidMethod.invoke(listing);
                    if (sellerUuid != null && sellerUuid.equals(target.getUniqueId())) {
                        java.lang.reflect.Method getIdMethod = listing.getClass().getMethod("getId");
                        java.util.UUID listingId = (java.util.UUID) getIdMethod.invoke(listing);
                        toCancel.add(listingId);
                    }
                }
                
                java.lang.reflect.Method cancelListingMethod = auctionManager.getClass().getMethod("cancelListing", java.util.UUID.class);
                for (java.util.UUID listingId : toCancel) {
                    cancelListingMethod.invoke(auctionManager, listingId);
                }
                plugin.getLogger().info("[Nexa Hook] Automatically cancelled " + toCancel.size() + " active auction listings for banned player " + target.getName());
            }
        } catch (Throwable t) {
            // Ignore reflection issues silently
        }

        // Send Discord Webhook
        plugin.getHistoryAndFreezeManager().sendDiscordWebhook(
                "Ban Alert ✘",
                "Player **" + playerName + "** was banned by **" + bannedBy + "** for **" + check + "**.\n" +
                "Duration: **" + duration + "**\n" +
                "Past bans count: **" + plugin.getHistoryAndFreezeManager().getBanCount(target.getUniqueId()) + "**",
                0xFF0000
        );

        // Title to the banned player
        String titleText = color(plugin.getConfig().getString("broadcast.ban-title", "&4&lBANNED"));
        String subtitleText = color(plugin.getConfig().getString("broadcast.ban-subtitle", "&cDetected: &f{check}")
                .replace("{check}", check));
        int fadeIn = plugin.getConfig().getInt("broadcast.ban-title-fadein", 10);
        int stay = plugin.getConfig().getInt("broadcast.ban-title-stay", 70);
        int fadeOut = plugin.getConfig().getInt("broadcast.ban-title-fadeout", 20);
        target.sendTitle(titleText, subtitleText, fadeIn, stay, fadeOut);

        // Broadcast
        if (plugin.getConfig().getBoolean("broadcast.enabled", true)) {
            String banMsg = color(plugin.getConfig().getString("broadcast.ban-message",
                            "&8▎ &4&lNEXA AC &8▎ &f{player} &7was removed by &c&lAntiCheat &7for &e{check}")
                    .replace("{player}", playerName).replace("{check}", check));

            for (Player online : Bukkit.getOnlinePlayers()) {
                online.sendMessage("");
                online.sendMessage(banMsg);
                online.sendMessage("");
            }

            // Ban sound
            try {
                Sound sound = Sound.valueOf(plugin.getConfig().getString("broadcast.ban-sound", "ENTITY_WITHER_DEATH"));
                float vol = (float) plugin.getConfig().getDouble("broadcast.ban-sound-volume", 0.5);
                float pitch = (float) plugin.getConfig().getDouble("broadcast.ban-sound-pitch", 1.0);
                for (Player online : Bukkit.getOnlinePlayers()) {
                    online.playSound(online.getLocation(), sound, vol, pitch);
                }
            } catch (Exception ignored) {}
        }

        // Console log
        plugin.getLogger().warning("[BAN] " + playerName + " banned for " + duration +
                " | Check: " + check + " | By: " + bannedBy);

        // Parse duration into expiry Date
        Date expiry = null;
        try {
            long ms = 0;
            if (duration.endsWith("d")) {
                ms = Long.parseLong(duration.replace("d", "")) * 24 * 60 * 60 * 1000L;
            } else if (duration.endsWith("h")) {
                ms = Long.parseLong(duration.replace("h", "")) * 60 * 60 * 1000L;
            } else if (duration.endsWith("m")) {
                ms = Long.parseLong(duration.replace("m", "")) * 60 * 1000L;
            } else if (duration.endsWith("s")) {
                ms = Long.parseLong(duration.replace("s", "")) * 1000L;
            }
            if (ms > 0) {
                expiry = new Date(System.currentTimeMillis() + ms);
            }
        } catch (Exception ignored) {}

        Date finalExpiry = expiry;
        String reasonStr = check + " (" + bannedBy + ")";

        // Execute lightning strike ban animation
        activeAnimations.put(target.getUniqueId(), target.getLocation());

        Location strikeLoc = target.getLocation();
        target.getWorld().strikeLightningEffect(strikeLoc);

        // Custom lightning sound from config
        try {
            String soundName = plugin.getConfig().getString("ban-effect.sound", "ENTITY_LIGHTNING_BOLT_THUNDER");
            float vol = (float) plugin.getConfig().getDouble("ban-effect.sound-volume", 2.0);
            float pitch = (float) plugin.getConfig().getDouble("ban-effect.sound-pitch", 1.0);
            target.getWorld().playSound(strikeLoc, Sound.valueOf(soundName), vol, pitch);
        } catch (Throwable ignored) {}

        // Schedule kick/ban after delay-ticks
        int delayTicks = plugin.getConfig().getInt("ban-effect.delay-ticks", 10);
        
        new BukkitRunnable() {
            @Override
            public void run() {
                activeAnimations.remove(target.getUniqueId());
                finalizeBan(target, playerName, reasonStr, finalExpiry, duration, check, bannedBy);
            }
        }.runTaskLater(plugin, (long) delayTicks);
    }

    private void finalizeBan(Player target, String playerName, String reasonStr, Date finalExpiry, String duration, String check, String bannedBy) {
        // Apply profile/name ban first so timed bans work on plain Paper
        try {
            Bukkit.getBanList(BanList.Type.NAME).addBan(playerName, reasonStr, finalExpiry, "NexaAC");
            if (plugin.getConfig().getBoolean("punishments.ban.ip-ban", false) &&
                    target.getAddress() != null && target.getAddress().getAddress() != null) {
                String ip = target.getAddress().getAddress().getHostAddress();
                Bukkit.getBanList(BanList.Type.IP).addBan(ip, reasonStr, finalExpiry, "NexaAC");
            }
        } catch (Exception ignored) {}

        // Always dispatch console ban command to integrate with Essentials, LiteBans, and override OP bypasses
        String timeArg = duration.replace("d", "d").replace("h", "h");
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tempban " + playerName + " " + timeArg + " " + reasonStr);
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "ban " + playerName + " " + reasonStr);

        String banScreen = color(plugin.getConfig().getString("punishments.ban.ban-screen",
                        "&4&lNexaAC\n\n&cYou have been banned.\n&7Reason: &f{check}\n&7Duration: &f{duration}\n&7Banned by: &f{by}\n\n&8Appeal at: your-server.com")
                .replace("{player}", playerName)
                .replace("{check}", check)
                .replace("{duration}", duration)
                .replace("{by}", bannedBy));
        if (target.isOnline()) {
            target.kickPlayer(banScreen);
        }
    }

    private void broadcastKick(Player target) {
        if (!plugin.getConfig().getBoolean("broadcast.enabled", true)) return;
        String kickMsg = color(plugin.getConfig().getString("broadcast.kick-message",
                        "&8▎ &e&lNEXA AC &8▎ &f{player} &7was kicked for suspicious activity")
                .replace("{player}", target.getName()));
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(kickMsg);
        }
        try {
            Sound sound = Sound.valueOf(plugin.getConfig().getString("broadcast.kick-sound", "ENTITY_VILLAGER_NO"));
            float vol = (float) plugin.getConfig().getDouble("broadcast.kick-sound-volume", 0.7);
            float pitch = (float) plugin.getConfig().getDouble("broadcast.kick-sound-pitch", 1.0);
            for (Player online : Bukkit.getOnlinePlayers()) {
                online.playSound(online.getLocation(), sound, vol, pitch);
            }
        } catch (Exception ignored) {}
    }

    private void cancelPendingReview(UUID uuid) {
        Integer taskId = pendingReviews.remove(uuid);
        if (taskId != null) Bukkit.getScheduler().cancelTask(taskId);
        pendingCheckReasons.remove(uuid);
    }

    public UUID getClaimingAdmin(UUID suspectUuid) {
        return claimedSuspects.get(suspectUuid);
    }

    public boolean claimPlayer(UUID suspectUuid, Player admin) {
        if (!hasPendingReview(suspectUuid)) return false;
        
        // If already claimed by someone else
        UUID currentClaimer = claimedSuspects.get(suspectUuid);
        if (currentClaimer != null) return false;

        // Stop the auto-ban timer task
        Integer taskId = pendingReviews.remove(suspectUuid);
        if (taskId != null) {
            Bukkit.getScheduler().cancelTask(taskId);
        }

        String reason = pendingCheckReasons.remove(suspectUuid);
        claimedSuspects.put(suspectUuid, admin.getUniqueId());
        if (reason != null) {
            claimedCheckReasons.put(suspectUuid, reason);
        }
        return true;
    }

    public boolean resolveClaim(UUID suspectUuid, Player admin, boolean approve) {
        UUID currentClaimer = claimedSuspects.get(suspectUuid);
        if (currentClaimer == null || !currentClaimer.equals(admin.getUniqueId())) return false;

        claimedSuspects.remove(suspectUuid);
        claimedCheckReasons.remove(suspectUuid);

        Player target = Bukkit.getPlayer(suspectUuid);
        String name = target != null ? target.getName() : suspectUuid.toString().substring(0, 8);

        if (approve) {
            if (target != null) {
                PlayerData data = plugin.getPlayerDataManager().getData(target);
                data.clearAllViolations();
            }
            admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Approved and closed review for " + name));
        } else {
            if (target != null) {
                String duration = plugin.getConfig().getString("punishments.ban.duration", "7d");
                executeBan(target, "Review Verdict", duration, admin.getName());
            } else {
                banOfflineByUuid(suspectUuid, "NexaAC Review Verdict", null);
            }
            admin.sendMessage(color("§8[§c§lNexaAC§8] §c✘ Banned and closed review for " + name));
        }
        return true;
    }

    public boolean hasPendingReview(UUID uuid) {
        return pendingReviews.containsKey(uuid) || claimedSuspects.containsKey(uuid);
    }

    public Map<UUID, String> getPendingReviews() {
        Map<UUID, String> all = new HashMap<>(pendingCheckReasons);
        all.putAll(claimedCheckReasons);
        return Collections.unmodifiableMap(all);
    }

    private boolean isHighlyReliableCheck(String check) {
        String c = check.toLowerCase();
        // Honeypots and AutoClicker pattern analysis are 100% false-positive proof.
        // Movement, Ping, Reach, and Packet checks are subject to server lag.
        return c.contains("triggerbot") || c.contains("autoclicker");
    }

    private boolean isStatisticalReviewOnlyCheck(String check) {
        String c = check.toLowerCase(Locale.ROOT);
        return c.contains("xray") || c.contains("freecam") || c.contains("triggerbot") || c.contains("autoclicker");
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void banOfflineByUuid(UUID uuid, String reason, Date expiry) {
        try {
            BanList.Type profileType = Enum.valueOf((Class<Enum>) BanList.Type.class, "PROFILE");
            BanList profileBanList = Bukkit.getBanList(profileType);
            org.bukkit.profile.PlayerProfile profile = Bukkit.createProfile(uuid);
            for (java.lang.reflect.Method method : profileBanList.getClass().getMethods()) {
                if (!method.getName().equals("addBan")) continue;
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 4 && "org.bukkit.profile.PlayerProfile".equals(params[0].getName())) {
                    method.invoke(profileBanList, profile, reason, expiry, "NexaAC");
                    return;
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            Bukkit.getBanList(BanList.Type.NAME).addBan(uuid.toString(), reason, expiry, "NexaAC");
        } catch (Exception ignored) {
        }
    }

    private String color(String msg) {
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        String reason = event.getReason().name();
        boolean disconnected = "DISCONNECTED".equals(reason);
        boolean timedOut = "TIMED_OUT".equals(reason) || "ERRONEOUS_STATE".equals(reason) || "KICKED".equals(reason);

        if (hasPendingReview(uuid)) {
            String check = pendingCheckReasons.getOrDefault(uuid, claimedCheckReasons.getOrDefault(uuid, "Pending Review"));
            if (disconnected) {
                String banReason = "Logged out during pending ban review for: " + check;
                banOfflineByUuid(uuid, banReason, null);
                Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "ban " + player.getName() + " " + banReason);
                plugin.getHistoryAndFreezeManager().sendDiscordWebhook(
                        "Autoban Evasion Alert ✘",
                        "Player **" + player.getName() + "** disconnected during pending review and was banned for evasion.",
                        0xFF0000
                );
            } else if (timedOut) {
                deferredReviews.put(uuid, check);
                for (Player staff : Bukkit.getOnlinePlayers()) {
                    if (staff.hasPermission("nexaac.admin")) {
                        staff.sendMessage(color("&8[&c&lNexaAC&8] &e" + player.getName() + " left during review (" + reason + "). Review resumes on rejoin."));
                    }
                }
            }
        }

        Integer taskId = pendingReviews.remove(uuid);
        if (taskId != null) {
            Bukkit.getScheduler().cancelTask(taskId);
        }
        pendingCheckReasons.remove(uuid);
        claimedSuspects.remove(uuid);
        claimedCheckReasons.remove(uuid);
        activeAnimations.remove(uuid);
        
        // Also remove if they were an admin claiming a suspect
        claimedSuspects.values().removeIf(adminUuid -> adminUuid.equals(uuid));
    }

    @EventHandler
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String deferredReason = deferredReviews.remove(player.getUniqueId());
        if (deferredReason == null || deferredReason.isBlank()) return;
        if (!plugin.getConfig().getBoolean("punishments.admin-review.enabled", true)) return;
        if (pendingReviews.containsKey(player.getUniqueId())) return;
        PlayerData data = plugin.getPlayerDataManager().getData(player);
        startAdminReview(player, data, deferredReason + " (resumed after reconnect)", Math.max(1, data.getViolations(deferredReason)));
    }
}
