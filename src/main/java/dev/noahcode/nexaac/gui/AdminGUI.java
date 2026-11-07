package dev.noahcode.nexaac.gui;

import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.checks.Check;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Admin GUI panel for NexaAC — a chest inventory-based control panel.
 * Equipped with config editor, in-game search, and premium layout designs.
 */
public class AdminGUI implements Listener {

    public static class AdminGUIHolder implements org.bukkit.inventory.InventoryHolder {
        private final String type;
        private final Player target;

        public AdminGUIHolder(String type) {
            this(type, null);
        }

        public AdminGUIHolder(String type, Player target) {
            this.type = type;
            this.target = target;
        }

        public String getType() { return type; }
        public Player getTarget() { return target; }

        @Override
        public Inventory getInventory() { return null; }
    }

    private final NexaAC plugin;

    // Titles
    private static final String MAIN_TITLE = "§d§lNexaAC §8» §7Control Panel";
    private static final String PLAYER_TITLE = "§d§lNexaAC §8» §7Player: §f";
    private static final String DIAGNOSTICS_TITLE = "§d§lNexaAC §8» §7Diagnostics: §f";
    private static final String CHECKS_TITLE = "§d§lNexaAC §8» §7Check Toggles";
    private static final String PENDING_TITLE = "§d§lNexaAC §8» §7Pending Reviews";
    private static final String CONFIG_TITLE = "§d§lNexaAC §8» §7Config Editor";

    // Active search query per admin: Admin UUID -> query string
    private final Map<UUID, String> searchQueries = new ConcurrentHashMap<>();
    // Awaiting chat input type per admin: Admin UUID -> chat action (e.g. "SEARCH_PLAYERS", "EDIT_CONFIG:<path>")
    private final Map<UUID, String> chatActions = new ConcurrentHashMap<>();
    // Current page for main panel: Admin UUID -> current page (0-indexed)
    private final Map<UUID, Integer> adminPages = new ConcurrentHashMap<>();

    // Paths available in config editor
    private static final List<String> EDITABLE_CONFIG_PATHS = Arrays.asList(
            "prefix",
            "debug",
            "alerts.log-to-console",
            "alerts.broadcast-threshold",
            "punishments.warn.threshold",
            "punishments.admin-review.threshold",
            "punishments.admin-review.review-time",
            "punishments.kick.threshold",
            "punishments.ban.threshold",
            "punishments.ban.duration",
            "checks.triggerbot.honeypot-count",
            "checks.triggerbot.honeypot-radius",
            "checks.triggerbot.duration-seconds",
            "checks.triggerbot.hit-threshold",
            "checks.esp.max-check-distance",
            "checks.esp.suspicion-threshold"
    );

    public AdminGUI(NexaAC plugin) {
        this.plugin = plugin;
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    // ===== MAIN PANEL =====
    public void openMainPanel(Player admin) {
        openMainPanel(admin, adminPages.getOrDefault(admin.getUniqueId(), 0));
    }

    public void openMainPanel(Player admin, int page) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("MAIN"), 54, format("&#d946ef&lNexaAC &#e2e8f0» &#6366f1&lControl Panel"));

        // Fill border with premium purple/magenta glass
        fillBorder(gui, createGlass(Material.PURPLE_STAINED_GLASS_PANE, " "));

        // Row 1 — Online players header or search bar info
        String query = searchQueries.get(admin.getUniqueId());
        if (query != null) {
            gui.setItem(4, createItem(Material.COMPASS, format("&#eab308&lActive Search: &#f1f5f9\"" + query + "\""),
                    format("&#94a3b8Showing only players matching query."),
                    format("&#94a3b8Click the Clear Search button below to reset.")));
        } else {
            gui.setItem(4, createItem(Material.BEACON, format("&#d946ef&lOnline Players"),
                    format("&#94a3b8Click a player head to view violations"),
                    format("&#94a3b8and manage their punishment status.")));
        }

        // Filter players
        List<Player> filteredPlayers = new ArrayList<>();
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (query != null && !online.getName().toLowerCase().contains(query.toLowerCase())) {
                continue;
            }
            filteredPlayers.add(online);
        }

        int itemsPerPage = 21; // 7 columns * 3 rows (slots 10-16, 19-25, 28-34)
        int maxPages = (int) Math.ceil((double) filteredPlayers.size() / itemsPerPage);
        if (page >= maxPages && maxPages > 0) {
            page = maxPages - 1;
        }
        if (page < 0) page = 0;
        adminPages.put(admin.getUniqueId(), page);

        int start = page * itemsPerPage;
        int end = Math.min(start + itemsPerPage, filteredPlayers.size());

        // Row 2-4 — Player heads (slots 10-34)
        int slot = 10;
        for (int i = start; i < end; i++) {
            while (slot % 9 == 0 || slot % 9 == 8) { 
                slot++; 
            }
            if (slot > 34) break;

            Player online = filteredPlayers.get(i);
            PlayerData data = plugin.getPlayerDataManager().getData(online);
            int totalVL = data.violations.values().stream().mapToInt(Integer::intValue).sum();

            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta meta = (SkullMeta) head.getItemMeta();
            meta.setOwningPlayer(online);
            String vlColor = totalVL > 30 ? "&#ef4444" : totalVL > 10 ? "&#eab308" : "&#22c55e";
            meta.setDisplayName(format("&#f1f5f9&l" + online.getName()));
            meta.setLore(Arrays.asList(
                    "",
                    format("&#94a3b8Total Violations: " + vlColor + totalVL),
                    format("&#94a3b8Ping: &#f1f5f9" + online.getPing() + "ms"),
                    format("&#94a3b8Gamemode: &#f1f5f9" + online.getGameMode().name()),
                    "",
                    plugin.getPunishmentManager().hasPendingReview(online.getUniqueId())
                            ? format("&#ef4444⚠ UNDER REVIEW") : format("&#22c55e✔ No flags"),
                    "",
                    format("&#eab308▶ Click to manage")
            ));
            head.setItemMeta(meta);
            gui.setItem(slot, head);
            slot++;
            if (slot % 9 == 0 || slot % 9 == 8) { slot++; } // skip right border
        }

        // Pagination buttons
        if (page > 0) {
            gui.setItem(48, createItem(Material.ARROW, format("&#eab308&lPrevious Page"), format("&#94a3b8Click to view previous page."), format("&#94a3b8Page: &#f1f5f9" + (page) + "/" + Math.max(1, maxPages))));
        }
        if (page < maxPages - 1) {
            gui.setItem(50, createItem(Material.ARROW, format("&#eab308&lNext Page"), format("&#94a3b8Click to view next page."), format("&#94a3b8Page: &#f1f5f9" + (page + 2) + "/" + Math.max(1, maxPages))));
        }

        // Row 5 — Action buttons
        gui.setItem(37, createItem(Material.REDSTONE_TORCH, format("&#ef4444&lPending Reviews"),
                format("&#94a3b8View players currently awaiting review."),
                "",
                format("&#eab308▶ Click to view")));

        gui.setItem(38, createGlass(Material.BLACK_STAINED_GLASS_PANE, " "));

        gui.setItem(39, createItem(Material.COAL, format("&#b91c1c&lBanned Players"),
                format("&#94a3b8View and unban players directly."),
                "",
                format("&#eab308▶ Click to view")));

        gui.setItem(40, createItem(Material.PAPER, format("&#d946ef&lVPN Whitelist"),
                format("&#94a3b8View and manage players who can bypass VPN checks."),
                "",
                format("&#eab308▶ Click to view")));

        gui.setItem(41, createItem(Material.PACKED_ICE, format("&#38bdf8&lFrozen Players"),
                format("&#94a3b8View and unfreeze players directly."),
                "",
                format("&#eab308▶ Click to view")));

        // Search options
        if (query != null) {
            gui.setItem(42, createItem(Material.BARRIER, format("&#ef4444&lClear Search"),
                    format("&#94a3b8Click to clear current search filter.")));
        } else {
            gui.setItem(42, createItem(Material.COMPASS, format("&#eab308&lSearch Players"),
                    format("&#94a3b8Filter online players list by name."),
                    "",
                    format("&#eab308▶ Click to search")));
        }

        gui.setItem(43, createItem(Material.EMERALD, format("&#d946ef&lReload Config"),
                format("&#94a3b8Reload current NexaAC configuration."),
                "",
                format("&#eab308▶ Click to reload")));

        admin.openInventory(gui);
        admin.playSound(admin.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.7f, 1.2f);
    }

    // ===== PLAYER DETAIL PANEL =====
    public void openPlayerPanel(Player admin, Player target) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("PLAYER", target), 54, PLAYER_TITLE + target.getName());
        fillBorder(gui, createGlass(Material.RED_STAINED_GLASS_PANE, " "));

        PlayerData data = plugin.getPlayerDataManager().getData(target);

        // Reflection to fetch Nexa stats safely
        String nexaBalance = "N/A";
        String nexaListings = "0";
        try {
            org.bukkit.plugin.Plugin nexaPlugin = Bukkit.getPluginManager().getPlugin("Nexa");
            if (nexaPlugin != null && nexaPlugin.isEnabled()) {
                java.lang.reflect.Method getInstanceMethod = nexaPlugin.getClass().getMethod("getInstance");
                Object nexaInstance = getInstanceMethod.invoke(null);
                
                // Get Balance
                java.lang.reflect.Method getEcoManagerMethod = nexaInstance.getClass().getMethod("getEconomyManager");
                Object ecoManager = getEcoManagerMethod.invoke(nexaInstance);
                java.lang.reflect.Method getBalanceMethod = ecoManager.getClass().getMethod("getBalance", org.bukkit.OfflinePlayer.class);
                double bal = (double) getBalanceMethod.invoke(ecoManager, target);
                nexaBalance = "$" + String.format("%.2f", bal);
                
                // Get Active Listings Count
                java.lang.reflect.Method getAuctionManagerMethod = nexaInstance.getClass().getMethod("getAuctionManager");
                Object auctionManager = getAuctionManagerMethod.invoke(nexaInstance);
                java.lang.reflect.Method getListingsMethod = auctionManager.getClass().getMethod("getListings");
                java.util.Collection<?> listings = (java.util.Collection<?>) getListingsMethod.invoke(auctionManager);
                int count = 0;
                for (Object listing : listings) {
                    java.lang.reflect.Method getSellerUuidMethod = listing.getClass().getMethod("getSellerUuid");
                    java.util.UUID sellerUuid = (java.util.UUID) getSellerUuidMethod.invoke(listing);
                    if (sellerUuid != null && sellerUuid.equals(target.getUniqueId())) {
                        count++;
                    }
                }
                nexaListings = String.valueOf(count);
            }
        } catch (Throwable ignored) {}

        // Row 1 — Player head (center top)
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(target);
        meta.setDisplayName("§f§l" + target.getName());
        int totalVL = data.violations.values().stream().mapToInt(Integer::intValue).sum();
        meta.setLore(Arrays.asList(
                "",
                "§7UUID: §8" + target.getUniqueId().toString().substring(0, 8) + "...",
                "§7Ping: §f" + target.getPing() + "ms",
                "§7Health: §c" + String.format("%.1f", target.getHealth()) + " ❤",
                "§7Gamemode: §f" + target.getGameMode().name(),
                "§7Total VL: §f" + totalVL
        ));
        head.setItemMeta(meta);
        gui.setItem(4, head);

        // Row 2 — Violation breakdown (slots 10-16)
        int vlSlot = 10;
        for (Map.Entry<String, Integer> entry : data.violations.entrySet()) {
            if (vlSlot > 16) break;
            if (vlSlot == 13 && plugin.getPunishmentManager().hasPendingReview(target.getUniqueId())) {
                vlSlot++;
            }
            int vl = entry.getValue();
            Material mat = vl > 30 ? Material.RED_CONCRETE : vl > 10 ? Material.YELLOW_CONCRETE : Material.GREEN_CONCRETE;
            gui.setItem(vlSlot, createItem(mat, "§f" + entry.getKey(),
                    "§7Violations: §f" + vl));
            vlSlot++;
        }
        if (data.violations.isEmpty()) {
            gui.setItem(13, createItem(Material.LIME_CONCRETE, "§a§lNo Violations",
                    "§7This player is clean!"));
        }

        UUID claimer = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
        if (plugin.getPunishmentManager().hasPendingReview(target.getUniqueId())) {
            if (claimer == null) {
                gui.setItem(13, createItem(Material.BELL, format("&#eab308&l❂ CLAIM BAN REVIEW"),
                        format("&#94a3b8Claim this suspect's review."),
                        format("&#94a3b8Stops the auto-ban countdown timer,"),
                        format("&#94a3b8and locks management of this player to you."),
                        "",
                        format("&#eab308▶ Click to claim review")));
            } else {
                String claimerName = Bukkit.getOfflinePlayer(claimer).getName();
                gui.setItem(13, createItem(Material.BELL, format("&#d946ef&l❂ REVIEW CLAIMED"),
                        format("&#94a3b8This review has been claimed by:"),
                        format("&#f1f5f9" + claimerName),
                        "",
                        format("&#94a3b8Only they can resolve this review.")));
            }
        }

        // Fill background with clean gray panes
        for (int i = 18; i < 45; i++) {
            if (i % 9 == 0 || i % 9 == 8) continue;
            gui.setItem(i, createGlass(Material.LIGHT_GRAY_STAINED_GLASS_PANE, " "));
        }

        // Row 3 — Administrative Actions (slots 20, 22, 24)
        gui.setItem(20, createItem(Material.LIME_DYE, "§a§lApprove",
                "§7Dismiss all flags for this player.",
                "§7Cancels any pending auto-ban.",
                "",
                "§a▶ Click to approve"));

        gui.setItem(22, createItem(Material.ORANGE_DYE, "§6§lKick",
                "§7Kick this player from the server.",
                "",
                "§6▶ Click to kick"));

        gui.setItem(24, createItem(Material.RED_DYE, "§c§lBan",
                "§7Ban this player immediately.",
                "§7Duration from config.",
                "",
                "§c▶ Click to ban"));

        gui.setItem(25, createItem(Material.GOLD_INGOT, "§6§lNexa Economy Stats",
                "§7Balance: §a" + nexaBalance,
                "§7Active Listings: §f" + nexaListings,
                "",
                "§eLinked to Nexa Market Engine."));

        // Row 4 — Cleanup & Rep (slots 29, 31, 33)
        gui.setItem(29, createItem(Material.PAPER, "§e§lClear Violations",
                "§7Reset all violation counters.",
                "",
                "§e▶ Click to clear"));

        boolean isFrozen = plugin.getHistoryAndFreezeManager().isFrozen(target.getUniqueId());
        gui.setItem(31, createItem(Material.PACKED_ICE, isFrozen ? "§b§lUnfreeze Player" : "§3§lFreeze Player",
                isFrozen ? "§7Release this player from freeze." : "§7Freeze this player in place.",
                "",
                isFrozen ? "§a▶ Click to Unfreeze" : "§c▶ Click to Freeze"));

        gui.setItem(33, createItem(Material.GOLDEN_APPLE, "§a§lForgive suspect",
                "§7Clears all their check violations.",
                "§7Resets their past ban counter to 0.",
                "§7Deactivates Strict Mode flags.",
                "",
                "§a▶ Click to forgive player"));

        // Row 5 — Navigation & Diagnostics (slots 38, 40, 42)
        gui.setItem(38, createItem(Material.ENDER_PEARL, "§d§lTeleport",
                "§7Teleport to this player to spectate.",
                "",
                "§d▶ Click to teleport"));

        gui.setItem(40, createItem(Material.BEACON, "§d§lDiagnostic Tools & Scans",
                "§7Open detailed diagnostic tools menu.",
                "§7Access X-Ray, CPS, Aim, Alt scanners, etc.",
                "",
                "§d▶ Click to open scans"));

        gui.setItem(42, createItem(Material.WRITABLE_BOOK, "§b§lFreeze Chat",
                "§7Send a private message to this player",
                "§7while they are frozen.",
                "",
                "§b▶ Click to chat"));

        // Row 6 — Back Button (slot 45) & Borders
        gui.setItem(45, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));

        admin.openInventory(gui);
    }

    // ===== PLAYER DIAGNOSTICS PANEL =====
    public void openDiagnosticsPanel(Player admin, Player target) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("DIAGNOSTICS", target), 54, DIAGNOSTICS_TITLE + target.getName());
        fillBorder(gui, createGlass(Material.PURPLE_STAINED_GLASS_PANE, " "));

        // Row 1 — Player head info (slot 4)
        ItemStack head = new ItemStack(Material.PLAYER_HEAD);
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwningPlayer(target);
        meta.setDisplayName("§f§l" + target.getName() + " §7- §dScans");
        meta.setLore(Arrays.asList("§7Select a diagnostic tool to run on this player."));
        head.setItemMeta(meta);
        gui.setItem(4, head);

        // Fill background with light gray panes
        for (int i = 9; i < 45; i++) {
            if (i % 9 == 0 || i % 9 == 8) continue;
            gui.setItem(i, createGlass(Material.LIGHT_GRAY_STAINED_GLASS_PANE, " "));
        }

        // Row 2 (slots 10, 12, 14, 16)
        gui.setItem(10, createItem(Material.DIAMOND_PICKAXE, "§b§lX-Ray Analysis", "§7Run real-time mining ratio check.", "", "§b▶ Click to scan"));
        gui.setItem(12, createItem(Material.WOODEN_SWORD, "§c§lCPS Monitor", "§7Toggle live click-speed monitoring.", "", "§c▶ Click to toggle"));
        gui.setItem(14, createItem(Material.ENDER_EYE, "§5§lAim Visualizer", "§7See exactly where they are looking.", "", "§5▶ Click to toggle"));
        gui.setItem(16, createItem(Material.CHEST, "§6§lInventory Spy", "§7Silently open their inventory.", "", "§6▶ Click to view"));

        // Row 3 (slots 19, 21, 23, 25)
        gui.setItem(19, createItem(Material.COMPASS, "§a§lNetwork & Ping", "§7Analyze their connection.", "", "§a▶ Click to check"));
        gui.setItem(21, createItem(Material.BOOK, "§e§lBan History", "§7View past bans and total VL.", "", "§e▶ Click to view"));
        gui.setItem(23, createItem(Material.NAME_TAG, "§9§lClient Scanner", "§7Detect Forge, Meteor, etc.", "", "§9▶ Click to scan"));
        gui.setItem(25, createItem(Material.GLASS, "§f§lFreecam Check", "§7Check line-of-sight blocks.", "", "§f▶ Click to check"));

        // Row 4 (slots 28, 30, 32, 34)
        gui.setItem(28, createItem(Material.ZOMBIE_HEAD, "§2§lFake Entity Test", "§7Spawn invis bot to test aura.", "", "§2▶ Click to spawn"));
        gui.setItem(30, createItem(Material.BARRIER, "§4§lGhost Block Scan", "§7Check for scaffold desyncs.", "", "§4▶ Click to scan"));
        gui.setItem(32, createItem(Material.NETHER_STAR, "§d§lAlt / IP Check", "§7Scan for alts on the same IP.", "", "§d▶ Click to scan"));
        gui.setItem(34, createItem(Material.LIGHT_BLUE_DYE, "§b§lTrigger Honeypot", "§7Manually launch TriggerBot honeypot", "§7test on this player.", "", "§b▶ Click to deploy test"));

        // Row 6 — Back Button (slot 45) to player panel
        gui.setItem(45, createItem(Material.ARROW, "§7§lBack", "§7Return to player control panel."));

        admin.openInventory(gui);
    }

    // ===== CHECKS TOGGLE PANEL =====
    public void openChecksPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("CHECKS"), 54, CHECKS_TITLE);
        fillBorder(gui, createGlass(Material.GRAY_STAINED_GLASS_PANE, " "));

        int slot = 10;
        for (Check check : plugin.getCheckManager().getChecks()) {
            if (slot > 43) break;
            if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }
            boolean enabled = check.isEnabled();
            gui.setItem(slot, createItem(
                    enabled ? Material.LIME_DYE : Material.GRAY_DYE,
                    (enabled ? "§a" : "§c") + check.getCheckName() + "." + check.getCheckType(),
                    "§7" + check.getDescription(),
                    "",
                    enabled ? "§a✔ Enabled" : "§c✘ Disabled",
                    "",
                    "§e▶ Click to toggle"));
            slot++;
        }

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    // ===== PENDING REVIEWS PANEL =====
    public void openPendingPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("PENDING"), 54, PENDING_TITLE);
        fillBorder(gui, createGlass(Material.RED_STAINED_GLASS_PANE, " "));

        Map<UUID, String> pending = plugin.getPunishmentManager().getPendingReviews();
        if (pending.isEmpty()) {
            gui.setItem(22, createItem(Material.LIME_CONCRETE, "§a§lNo Pending Reviews",
                    "§7All clear! No players under review."));
        } else {
            int slot = 10;
            for (Map.Entry<UUID, String> entry : pending.entrySet()) {
                if (slot > 34) break;
                if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }
                Player target = Bukkit.getPlayer(entry.getKey());
                if (target == null) continue;

                UUID claimerUuid = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                String claimerLore = claimerUuid != null 
                        ? "§7Claimed by: §d" + Bukkit.getOfflinePlayer(claimerUuid).getName() 
                        : "§7Status: §e⏰ Awaiting review";

                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                meta.setOwningPlayer(target);
                meta.setDisplayName("§c§l" + target.getName());
                meta.setLore(Arrays.asList(
                        "",
                        "§7Check: §c" + entry.getValue(),
                        claimerLore,
                        "",
                        "§e▶ Click to manage"
                ));
                head.setItemMeta(meta);
                gui.setItem(slot, head);
                slot++;
            }
        }

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    private static final String BANNED_TITLE = "§d§lNexaAC §8» §7Banned Players";

    // ===== BANNED PLAYERS PANEL =====
    public void openBannedPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("BANNED"), 54, BANNED_TITLE);
        fillBorder(gui, createGlass(Material.RED_STAINED_GLASS_PANE, " "));

        @SuppressWarnings("unchecked")
        Set<org.bukkit.BanEntry> bans = (Set) Bukkit.getBanList(BanList.Type.NAME).getEntries();

        if (bans.isEmpty()) {
            gui.setItem(22, createItem(Material.LIME_CONCRETE, "§a§lNo Banned Players",
                    "§7The ban list is currently empty."));
        } else {
            int slot = 10;
            for (org.bukkit.BanEntry<?> entry : bans) {
                if (slot > 34) break;
                if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }

                String name = entry.getTarget();
                gui.setItem(slot, createItem(Material.SKELETON_SKULL, "§c§l" + name,
                        "§7Reason: §f" + entry.getReason(),
                        "§7Banned By: §f" + entry.getSource(),
                        "§7Expiry: §f" + (entry.getExpiration() != null ? entry.getExpiration().toString() : "Permanent"),
                        "",
                        "§a▶ Click to Unban / Pardon"));
                slot++;
            }
        }

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    private static final String FROZEN_TITLE = "§d§lNexaAC §8» §bFrozen Players";

    // ===== FROZEN PLAYERS PANEL =====
    public void openFrozenPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("FROZEN"), 54, FROZEN_TITLE);
        fillBorder(gui, createGlass(Material.LIGHT_BLUE_STAINED_GLASS_PANE, " "));

        Map<UUID, Location> frozen = plugin.getHistoryAndFreezeManager().getFrozenPlayers();

        if (frozen.isEmpty()) {
            gui.setItem(22, createItem(Material.BLUE_ICE, "§b§lNo Frozen Players",
                    "§7No players are currently frozen."));
        } else {
            int slot = 10;
            for (UUID uuid : frozen.keySet()) {
                if (slot > 34) break;
                if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }

                Player target = Bukkit.getPlayer(uuid);
                if (target == null) continue;

                ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                SkullMeta meta = (SkullMeta) head.getItemMeta();
                if (meta != null) {
                    meta.setOwningPlayer(target);
                    meta.setDisplayName("§b§l" + target.getName());
                    meta.setLore(Arrays.asList(
                            "",
                            "§7Location: §f" + target.getLocation().getBlockX() + ", " + target.getLocation().getBlockY() + ", " + target.getLocation().getBlockZ(),
                            "",
                            "§a▶ Click to Unfreeze"
                    ));
                    head.setItemMeta(meta);
                }
                gui.setItem(slot, head);
                slot++;
            }
        }
        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    public static final String OWNER_TITLE = "§d§lNexaAC §8» §5§lOwner Dashboard";
    public static final String VPN_WHITELIST_TITLE = "§d§lNexaAC §8» §dVPN Whitelist";

    // ===== OWNER DASHBOARD PANEL =====
    public void openOwnerPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("OWNER"), 54, OWNER_TITLE);
        fillBorder(gui, createGlass(Material.PURPLE_STAINED_GLASS_PANE, " "));

        // Toggles / Configs
        gui.setItem(20, createItem(Material.COMPARATOR, "§b§lCheck Toggles",
                "§7Enable or disable individual checks.",
                "",
                "§e▶ Click to configure"));

        gui.setItem(22, createItem(Material.WRITABLE_BOOK, "§a§lConfig Editor",
                "§7Edit NexaAC settings in-game.",
                "",
                "§e▶ Click to open"));

        // VPN blocker status toggle button
        boolean vpnEnabled = plugin.getConfig().getBoolean("vpn.enabled", true);
        String vpnName = vpnEnabled ? "§a§lVPN Blocker: ENABLED" : "§c§lVPN Blocker: DISABLED";
        Material vpnMat = vpnEnabled ? Material.REDSTONE_TORCH : Material.LEVER;
        gui.setItem(24, createItem(vpnMat, vpnName,
                "§7Query ip-api JSON data to automatically",
                "§7block proxy and cloud hosting VPNs.",
                "",
                vpnEnabled ? "§c▶ Click to Disable" : "§a▶ Click to Enable"));

        gui.setItem(31, createItem(Material.EMERALD, "§d§lReload Config",
                "§7Reload current NexaAC configuration.",
                "",
                "§e▶ Click to reload"));

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Close dashboard."));
        admin.openInventory(gui);
    }

    // ===== VPN WHITELIST PANEL =====
    public void openVpnWhitelistPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("VPN_WHITELIST"), 54, VPN_WHITELIST_TITLE);
        fillBorder(gui, createGlass(Material.YELLOW_STAINED_GLASS_PANE, " "));

        List<String> whitelist = plugin.getHistoryAndFreezeManager().getVpnBypassList();

        if (whitelist.isEmpty()) {
            gui.setItem(22, createItem(Material.PAPER, "§b§lWhitelist Empty",
                    "§7No players are whitelisted."));
        } else {
            int slot = 10;
            for (String name : whitelist) {
                if (slot > 34) break;
                if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }

                gui.setItem(slot, createItem(Material.PAPER, "§f§l" + name,
                        "§7Has VPN check bypass permission.",
                        "",
                        "§c▶ Click to Remove Whitelist"));
                slot++;
            }
        }

        // Search / Add player to whitelist button
        gui.setItem(40, createItem(Material.COMPASS, "§e§lAdd Player to Whitelist",
                "§7Register player name to bypass VPN checks.",
                "",
                "§e▶ Click to add"));

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    // ===== CONFIG EDITOR PANEL =====
    public void openConfigPanel(Player admin) {
        Inventory gui = Bukkit.createInventory(new AdminGUIHolder("CONFIG"), 54, CONFIG_TITLE);
        fillBorder(gui, createGlass(Material.MAGENTA_STAINED_GLASS_PANE, " "));

        String query = searchQueries.get(admin.getUniqueId());
        if (query != null) {
            gui.setItem(4, createItem(Material.COMPASS, "§e§lSearch Filter: §f\"" + query + "\"",
                    "§7Showing configs matching query.",
                    "§7Click the Clear Search button below to reset."));
        } else {
            gui.setItem(4, createItem(Material.BOOK, "§d§lConfig Editor",
                    "§7Click any option to edit its value in-game."));
        }

        int slot = 10;
        for (String path : EDITABLE_CONFIG_PATHS) {
            if (slot > 34) break;
            if (slot % 9 == 0 || slot % 9 == 8) { slot++; continue; }

            // Filter configs by search
            if (query != null && !path.toLowerCase().contains(query.toLowerCase())) {
                continue;
            }

            Object val = plugin.getConfig().get(path);
            String displayVal = val != null ? val.toString() : "null";
            Material icon = val instanceof Boolean ? Material.REDSTONE : Material.GOLD_INGOT;

            gui.setItem(slot, createItem(icon, "§b" + path,
                    "§7Current value: §f" + displayVal,
                    "",
                    "§e▶ Click to edit"));
            slot++;
        }

        // Search option
        if (query != null) {
            gui.setItem(40, createItem(Material.BARRIER, "§c§lClear Search",
                    "§7Click to clear current search filter."));
        } else {
            gui.setItem(40, createItem(Material.COMPASS, "§e§lSearch Config",
                    "§7Search configuration values by key.",
                    "",
                    "§e▶ Click to search"));
        }

        gui.setItem(49, createItem(Material.ARROW, "§7§lBack", "§7Return to main panel."));
        admin.openInventory(gui);
    }

    // ===== CLICK HANDLER =====
    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player admin)) return;
        if (!(event.getInventory().getHolder() instanceof AdminGUIHolder holder)) return;

        event.setCancelled(true);

        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;

        String type = holder.getType();
        Player target = holder.getTarget();

        // --- MAIN PANEL clicks ---
        if (type.equals("MAIN")) {
            if (clicked.getType() == Material.PLAYER_HEAD) {
                SkullMeta meta = (SkullMeta) clicked.getItemMeta();
                if (meta.getOwningPlayer() != null) {
                    Player t = meta.getOwningPlayer().getPlayer();
                    if (t != null) {
                        openPlayerPanel(admin, t);
                    }
                }
            } else if (clicked.getType() == Material.REDSTONE_TORCH) {
                openPendingPanel(admin);
            } else if (clicked.getType() == Material.COMPARATOR) {
                openChecksPanel(admin);
            } else if (clicked.getType() == Material.COAL) {
                openBannedPanel(admin);
            } else if (clicked.getType() == Material.PACKED_ICE) {
                openFrozenPanel(admin);
            } else if (clicked.getType() == Material.PAPER) {
                openVpnWhitelistPanel(admin);
            } else if (clicked.getType() == Material.COMPASS) {
                chatActions.put(admin.getUniqueId(), "SEARCH_PLAYERS");
                admin.closeInventory();
                admin.sendMessage("");
                admin.sendMessage("§d§l[NexaAC] §eEnter player name query to search (or type 'cancel' to abort):");
                admin.sendMessage("");
            } else if (clicked.getType() == Material.BARRIER) {
                searchQueries.remove(admin.getUniqueId());
                openMainPanel(admin);
            } else if (clicked.getType() == Material.EMERALD) {
                plugin.reloadConfigSafely();
                admin.sendMessage(color("§8[§c§lNexaAC§8] §aConfiguration reloaded!"));
                admin.playSound(admin.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
                openMainPanel(admin);
            } else if (clicked.getType() == Material.ARROW) {
                String itemName = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                if (itemName.equals("Next Page")) {
                    int page = adminPages.getOrDefault(admin.getUniqueId(), 0);
                    openMainPanel(admin, page + 1);
                } else if (itemName.equals("Previous Page")) {
                    int page = adminPages.getOrDefault(admin.getUniqueId(), 0);
                    openMainPanel(admin, page - 1);
                }
            }
        }

        // --- PLAYER PANEL clicks ---
        if (type.equals("PLAYER")) {
            if (target == null) { admin.closeInventory(); return; }
            String targetName = target.getName();

            UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
            if (claimingAdmin != null && !claimingAdmin.equals(admin.getUniqueId())) {
                String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                admin.sendMessage(color("§8[§c§lNexaAC§8] §cOnly " + claimerName + " can manage " + targetName + " as they have claimed their review."));
                admin.closeInventory();
                return;
            }

            switch (clicked.getType()) {
                case LIME_DYE -> {
                    UUID claimer = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                    if (claimer != null && claimer.equals(admin.getUniqueId())) {
                        plugin.getPunishmentManager().resolveClaim(target.getUniqueId(), admin, true);
                    } else {
                        plugin.getPunishmentManager().approvePlayer(target.getUniqueId(), admin);
                        admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Approved " + targetName));
                    }
                    admin.playSound(admin.getLocation(), Sound.ENTITY_VILLAGER_YES, 1.0f, 1.0f);
                    openPlayerPanel(admin, target);
                }
                case ORANGE_DYE -> {
                    target.kickPlayer(color("&c&lKicked by NexaAC\n&7Admin: " + admin.getName()));
                    admin.closeInventory();
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §6Kicked " + targetName));
                }
                case RED_DYE -> {
                    UUID claimer = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                    if (claimer != null && claimer.equals(admin.getUniqueId())) {
                        plugin.getPunishmentManager().resolveClaim(target.getUniqueId(), admin, false);
                    } else {
                        plugin.getPunishmentManager().punishPlayer(target.getUniqueId(), admin);
                        admin.sendMessage(color("§8[§c§lNexaAC§8] §c✘ Banned " + targetName));
                    }
                    admin.closeInventory();
                }
                case PAPER -> {
                    PlayerData data = plugin.getPlayerDataManager().getData(target);
                    data.clearAllViolations();
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §eCleared violations for " + targetName));
                    admin.playSound(admin.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
                    openPlayerPanel(admin, target);
                }
                case PACKED_ICE -> {
                    boolean currentlyFrozen = plugin.getHistoryAndFreezeManager().isFrozen(target.getUniqueId());
                    if (currentlyFrozen) {
                        plugin.getHistoryAndFreezeManager().unfreezePlayer(target);
                        admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Unfrozen " + targetName));
                        admin.playSound(admin.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                    } else {
                        plugin.getHistoryAndFreezeManager().freezePlayer(target);
                        admin.sendMessage(color("§8[§c§lNexaAC§8] §b❄ Frozen " + targetName));
                        admin.playSound(admin.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.0f, 1.0f);
                    }
                    openPlayerPanel(admin, target);
                }
                case GOLDEN_APPLE -> {
                    plugin.getHistoryAndFreezeManager().forgivePlayer(target.getUniqueId());
                    PlayerData data = plugin.getPlayerDataManager().getData(target);
                    if (data != null) data.clearAllViolations();
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Suspect " + targetName + " has been forgiven. Strict mode deactivated!"));
                    target.sendMessage(color("&8[&d&lNexaAC&8] &aYou have been forgiven by an admin. Your reputation has been fully restored!"));
                    admin.playSound(admin.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 0.8f);
                    openPlayerPanel(admin, target);
                }
                case ENDER_PEARL -> {
                    admin.teleport(target.getLocation());
                    admin.closeInventory();
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §dTeleported to " + targetName));
                }
                case BEACON -> {
                    openDiagnosticsPanel(admin, target);
                }
                case WRITABLE_BOOK -> {
                    chatActions.put(admin.getUniqueId(), "FREEZE_CHAT:" + target.getUniqueId().toString());
                    admin.closeInventory();
                    admin.sendMessage("");
                    admin.sendMessage("§d§l[NexaAC] §eEnter the message to send to §f" + targetName + " §e(or type 'cancel' to abort):");
                    admin.sendMessage("");
                }
                case BELL -> {
                    UUID claimer = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                    if (claimer == null) {
                        plugin.getPunishmentManager().claimPlayer(target.getUniqueId(), admin);
                        admin.sendMessage(color("§8[§c§lNexaAC§8] §aYou have successfully claimed the review for " + targetName));
                        admin.playSound(admin.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1.0f, 1.0f);
                        openPlayerPanel(admin, target);
                    }
                }
                case ARROW -> openMainPanel(admin);
            }
        }

        // --- DIAGNOSTICS PANEL clicks ---
        if (type.equals("DIAGNOSTICS")) {
            if (target == null) { admin.closeInventory(); return; }
            String targetName = target.getName();

            UUID claimingAdmin = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
            if (claimingAdmin != null && !claimingAdmin.equals(admin.getUniqueId())) {
                String claimerName = Bukkit.getOfflinePlayer(claimingAdmin).getName();
                admin.sendMessage(color("§8[§c§lNexaAC§8] §cOnly " + claimerName + " can run diagnostics on " + targetName + " as they have claimed their review."));
                admin.closeInventory();
                return;
            }

            switch (clicked.getType()) {
                case DIAMOND_PICKAXE -> {
                    plugin.getAdminToolManager().runXrayCheck(admin, target);
                }
                case WOODEN_SWORD -> {
                    plugin.getAdminToolManager().toggleCpsMonitor(admin, target);
                }
                case ENDER_EYE -> {
                    plugin.getAdminToolManager().toggleAimVisualizer(admin, target);
                }
                case CHEST -> {
                    plugin.getAdminToolManager().openInventorySpy(admin, target);
                }
                case COMPASS -> {
                    plugin.getAdminToolManager().runPingMonitor(admin, target);
                }
                case BOOK -> {
                    plugin.getAdminToolManager().runHistoryCheck(admin, target);
                }
                case NAME_TAG -> {
                    plugin.getAdminToolManager().runClientCheck(admin, target);
                }
                case GLASS -> {
                    plugin.getAdminToolManager().runFreecamCheck(admin, target);
                }
                case ZOMBIE_HEAD -> {
                    plugin.getAdminToolManager().spawnFakeEntity(admin, target);
                }
                case BARRIER -> {
                    plugin.getAdminToolManager().runGhostBlockScan(admin, target);
                }
                case NETHER_STAR -> {
                    plugin.getAdminToolManager().runAltsCheck(admin, target);
                }
                case LIGHT_BLUE_DYE -> {
                    plugin.getCheckManager().triggerBot.deploySuspicion(target);
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §bDeployed triggerbot honeypot test on " + targetName));
                    admin.playSound(admin.getLocation(), Sound.ENTITY_EGG_THROW, 1.0f, 1.0f);
                }
                case ARROW -> openPlayerPanel(admin, target);
            }
        }

        // --- CHECKS PANEL clicks ---
        if (type.equals("CHECKS")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.LIME_DYE || clicked.getType() == Material.GRAY_DYE) {
                String checkName = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                String configPath = "checks." + checkName.split("\\.")[0].toLowerCase() + ".enabled";
                boolean current = plugin.getConfig().getBoolean(configPath, true);
                plugin.getConfig().set(configPath, !current);
                plugin.saveConfig();
                admin.playSound(admin.getLocation(), Sound.UI_BUTTON_CLICK, 1.0f, current ? 0.5f : 2.0f);
                openChecksPanel(admin);
            }
        }

        // --- PENDING PANEL clicks ---
        if (type.equals("PENDING")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.PLAYER_HEAD) {
                SkullMeta meta = (SkullMeta) clicked.getItemMeta();
                if (meta.getOwningPlayer() != null) {
                    Player t = meta.getOwningPlayer().getPlayer();
                    if (t != null) openPlayerPanel(admin, t);
                }
            }
        }

        // --- BANNED PANEL clicks ---
        if (type.equals("BANNED")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.SKELETON_SKULL) {
                String targetName = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                plugin.getHistoryAndFreezeManager().unbanPlayer(targetName);
                admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Unbanned / Pardoned " + targetName));
                admin.playSound(admin.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.5f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> openBannedPanel(admin), 1L);
            }
        }

        // --- FROZEN PANEL clicks ---
        if (type.equals("FROZEN")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.PLAYER_HEAD) {
                String targetName = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                Player t = Bukkit.getPlayer(targetName);
                if (t != null) {
                    plugin.getHistoryAndFreezeManager().unfreezePlayer(t);
                    admin.sendMessage(color("§8[§c§lNexaAC§8] §a✔ Unfrozen " + targetName));
                    admin.playSound(admin.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                }
                Bukkit.getScheduler().runTaskLater(plugin, () -> openFrozenPanel(admin), 1L);
            }
        }

        // --- OWNER DASHBOARD PANEL clicks ---
        if (type.equals("OWNER")) {
            if (clicked.getType() == Material.ARROW) {
                admin.closeInventory();
            } else if (clicked.getType() == Material.COMPARATOR) {
                openChecksPanel(admin);
            } else if (clicked.getType() == Material.WRITABLE_BOOK) {
                openConfigPanel(admin);
            } else if (clicked.getType() == Material.REDSTONE_TORCH || clicked.getType() == Material.LEVER) {
                boolean current = plugin.getConfig().getBoolean("vpn.enabled", true);
                plugin.getConfig().set("vpn.enabled", !current);
                plugin.saveConfig();
                admin.playSound(admin.getLocation(), Sound.UI_BUTTON_CLICK, 1.0f, current ? 0.5f : 2.0f);
                openOwnerPanel(admin);
            } else if (clicked.getType() == Material.EMERALD) {
                plugin.reloadConfigSafely();
                admin.sendMessage(color("§8[§c§lNexaAC§8] §aConfiguration reloaded!"));
                admin.playSound(admin.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
                openOwnerPanel(admin);
            }
        }

        // --- VPN WHITELIST PANEL clicks ---
        if (type.equals("VPN_WHITELIST")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.PAPER) {
                String targetName = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                plugin.getHistoryAndFreezeManager().removeVpnBypass(targetName);
                admin.sendMessage(color("§8[§c§lNexaAC§8] §cRemoved " + targetName + " from VPN Whitelist."));
                admin.playSound(admin.getLocation(), Sound.ENTITY_ITEM_BREAK, 1.0f, 1.0f);
                openVpnWhitelistPanel(admin);
            } else if (clicked.getType() == Material.COMPASS) {
                chatActions.put(admin.getUniqueId(), "ADD_VPN_WHITELIST");
                admin.closeInventory();
                admin.sendMessage("");
                admin.sendMessage("§d§l[NexaAC] §eEnter player name to ADD to the VPN whitelist (or type 'cancel' to abort):");
                admin.sendMessage("");
            }
        }

        // --- CONFIG EDITOR PANEL clicks ---
        if (type.equals("CONFIG")) {
            if (clicked.getType() == Material.ARROW) {
                openMainPanel(admin);
            } else if (clicked.getType() == Material.COMPASS) {
                chatActions.put(admin.getUniqueId(), "SEARCH_CONFIG");
                admin.closeInventory();
                admin.sendMessage("");
                admin.sendMessage("§d§l[NexaAC] §eEnter config path query to search (or type 'cancel' to abort):");
                admin.sendMessage("");
            } else if (clicked.getType() == Material.BARRIER) {
                searchQueries.remove(admin.getUniqueId());
                openConfigPanel(admin);
            } else {
                String rawPath = ChatColor.stripColor(clicked.getItemMeta().getDisplayName());
                if (EDITABLE_CONFIG_PATHS.contains(rawPath)) {
                    chatActions.put(admin.getUniqueId(), "EDIT_CONFIG:" + rawPath);
                    admin.closeInventory();
                    admin.sendMessage("");
                    admin.sendMessage("§d§l[NexaAC] §eEnter the new value for §f" + rawPath + " §e(current: §f" + plugin.getConfig().get(rawPath) + "§e). Type 'cancel' to abort:");
                    admin.sendMessage("");
                }
            }
        }
    }

    // ===== CHAT INPUT INTERCEPTOR =====
    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        
        // Intercept frozen players' chat
        if (plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
            event.setCancelled(true);
            String frozenMsg = event.getMessage();
            player.sendMessage("§8[§b❄ Freeze Chat§8] §7You: §f" + frozenMsg);
            for (Player admin : Bukkit.getOnlinePlayers()) {
                if (admin.hasPermission("nexaac.admin")) {
                    admin.sendMessage("§8[§b❄ Freeze Chat§8] §c" + player.getName() + ": §f" + frozenMsg);
                }
            }
            // Relock screen immediately on next tick
            player.removeMetadata("freeze_chat_unlocked", plugin);
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline() && plugin.getHistoryAndFreezeManager().isFrozen(player.getUniqueId())) {
                    plugin.getHistoryAndFreezeManager().openFreezeScreen(player);
                }
            });
            return;
        }

        String action = chatActions.remove(player.getUniqueId());
        if (action == null) return;

        event.setCancelled(true);
        String msg = event.getMessage().trim();

        if (msg.equalsIgnoreCase("cancel")) {
            player.sendMessage("§d§l[NexaAC] §7Action cancelled.");
            // Reopen matching panels back on main thread
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (action.startsWith("EDIT_CONFIG") || action.equals("SEARCH_CONFIG")) {
                    openConfigPanel(player);
                } else if (action.equals("ADD_VPN_WHITELIST")) {
                    openVpnWhitelistPanel(player);
                } else {
                    openMainPanel(player);
                }
            });
            return;
        }

        if (action.equals("ADD_VPN_WHITELIST")) {
            Bukkit.getScheduler().runTask(plugin, () -> {
                plugin.getHistoryAndFreezeManager().addVpnBypass(msg);
                player.sendMessage("§d§l[NexaAC] §aSuccessfully added §f" + msg + " §ato the VPN whitelist!");
                player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                openVpnWhitelistPanel(player);
            });
        } else if (action.startsWith("FREEZE_CHAT:")) {
            String targetUuidStr = action.substring("FREEZE_CHAT:".length());
            try {
                Player target = Bukkit.getPlayer(UUID.fromString(targetUuidStr));
                if (target != null && target.isOnline()) {
                    target.sendMessage("§8[§b❄ Freeze Chat§8] §c" + player.getName() + ": §f" + msg);
                    player.sendMessage("§8[§b❄ Freeze Chat§8] §7To " + target.getName() + ": §f" + msg);
                } else {
                    player.sendMessage("§d§l[NexaAC] §cPlayer is no longer online.");
                }
            } catch (Exception e) {}
            Bukkit.getScheduler().runTask(plugin, () -> {
                Player target = Bukkit.getPlayer(UUID.fromString(targetUuidStr));
                if (target != null) openPlayerPanel(player, target);
                else openMainPanel(player);
            });
        } else if (action.equals("SEARCH_PLAYERS")) {
            searchQueries.put(player.getUniqueId(), msg);
            Bukkit.getScheduler().runTask(plugin, () -> openMainPanel(player));
        } else if (action.equals("SEARCH_CONFIG")) {
            searchQueries.put(player.getUniqueId(), msg);
            Bukkit.getScheduler().runTask(plugin, () -> openConfigPanel(player));
        } else if (action.startsWith("EDIT_CONFIG:")) {
            String path = action.substring("EDIT_CONFIG:".length());
            Object current = plugin.getConfig().get(path);

            Bukkit.getScheduler().runTask(plugin, () -> {
                try {
                    if (current instanceof Boolean) {
                        plugin.getConfig().set(path, Boolean.parseBoolean(msg));
                    } else if (current instanceof Integer) {
                        plugin.getConfig().set(path, Integer.parseInt(msg));
                    } else if (current instanceof Double) {
                        plugin.getConfig().set(path, Double.parseDouble(msg));
                    } else {
                        plugin.getConfig().set(path, msg);
                    }
                    plugin.saveConfig();
                    player.sendMessage("§d§l[NexaAC] §aSuccessfully set §f" + path + " §ato §f" + msg);
                    player.playSound(player.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
                } catch (Exception e) {
                    player.sendMessage("§d§l[NexaAC] §cInvalid value format for path §f" + path);
                }
                openConfigPanel(player);
            });
        }
    }

    // ===== HELPERS =====
    private ItemStack createItem(Material material, String name, String... lore) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
        item.setItemMeta(meta);
        return item;
    }

    private ItemStack createGlass(Material material, String name) {
        ItemStack glass = new ItemStack(material);
        ItemMeta meta = glass.getItemMeta();
        meta.setDisplayName(name);
        glass.setItemMeta(meta);
        return glass;
    }

    private void fillBorder(Inventory inv, ItemStack glass) {
        for (int i = 0; i < 9; i++) inv.setItem(i, glass);
        for (int i = 45; i < 54; i++) inv.setItem(i, glass);
        for (int i = 9; i < 45; i += 9) inv.setItem(i, glass);
        for (int i = 17; i < 54; i += 9) inv.setItem(i, glass);
    }

    private String color(String msg) {
        return ChatColor.translateAlternateColorCodes('&', msg);
    }

    private String format(String msg) {
        if (msg == null) return "";
        java.util.regex.Pattern hexPattern = java.util.regex.Pattern.compile("&#([A-Fa-f0-9]{6})");
        java.util.regex.Matcher matcher = hexPattern.matcher(msg);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            String color = matcher.group(1);
            StringBuilder sb = new StringBuilder("§x");
            for (char c : color.toCharArray()) {
                sb.append('§').append(c);
            }
            matcher.appendReplacement(buffer, sb.toString());
        }
        matcher.appendTail(buffer);
        return ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }
}
