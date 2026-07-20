package dev.yourname.nexaac.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import dev.yourname.nexaac.NexaAC;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonArray;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class RestAPI {
    private final NexaAC plugin;
    private HttpServer server;

    public RestAPI(NexaAC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("api.enabled", true)) return;
        
        int port = plugin.getConfig().getInt("api.port", 8080);
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            server.createContext("/api/unban", new UnbanHandler());
            server.createContext("/api/stats", new StatsHandler());
            server.createContext("/api/player", new PlayerHandler());
            server.createContext("/api/freeze", new FreezeHandler());
            server.createContext("/api/players", new PlayersHandler());
            server.createContext("/api/approve", new ApproveHandler());
            server.createContext("/api/kick", new KickHandler());
            server.createContext("/api/ban", new BanHandler());
            server.createContext("/api/clear", new ClearHandler());
            server.createContext("/api/history", new HistoryHandler());
            server.createContext("/api/command", new CommandHandler());
            server.createContext("/api/verify", new VerifyHandler());
            server.createContext("/api/isbanned", new IsBannedHandler());
            server.createContext("/api/performance", new PerformanceHandler());
            server.createContext("/api/inventory", new InventoryHandler());
            server.setExecutor(null);
            server.start();
            plugin.getLogger().info("REST API started on port " + port);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to start REST API: " + e.getMessage());
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String getApiKey(HttpExchange exchange) {
        String auth = exchange.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        String query = exchange.getRequestURI().getQuery();
        if (query != null) {
            for (String param : query.split("&")) {
                String[] pair = param.split("=");
                if (pair.length > 1 && pair[0].equalsIgnoreCase("key")) {
                    return pair[1].trim();
                }
            }
        }
        return "";
    }

    private class StatsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                JsonObject json = new JsonObject();
                json.addProperty("online_players", Bukkit.getOnlinePlayers().size());
                json.addProperty("active_checks", plugin.getCheckManager().getCheckCount());
                json.addProperty("pending_reviews", plugin.getPunishmentManager().getPendingReviews().size());
                json.addProperty("frozen_players", plugin.getHistoryAndFreezeManager().getFrozenPlayers().size());

                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class PlayersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                JsonArray arr = new JsonArray();
                for (Player p : Bukkit.getOnlinePlayers()) {
                    arr.add(p.getName());
                }

                JsonObject json = new JsonObject();
                json.add("players", arr);
                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class PlayerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                String query = exchange.getRequestURI().getQuery();
                String targetName = "";
                if (query != null) {
                    for (String param : query.split("&")) {
                        String[] pair = param.split("=");
                        if (pair.length > 1 && pair[0].equalsIgnoreCase("player")) {
                            targetName = pair[1].trim();
                        }
                    }
                }

                if (targetName.isEmpty()) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player parameter\"}");
                    return;
                }

                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendResponse(exchange, 404, "{\"error\":\"Player not online\"}");
                    return;
                }

                dev.yourname.nexaac.data.PlayerData data = plugin.getPlayerDataManager().getData(target);
                JsonObject json = new JsonObject();
                json.addProperty("player", target.getName());
                json.addProperty("uuid", target.getUniqueId().toString());
                json.addProperty("ping", target.getPing());
                json.addProperty("total_vl", data.getTotalViolations());
                json.addProperty("frozen", plugin.getHistoryAndFreezeManager().isFrozen(target.getUniqueId()));
                
                UUID claimer = plugin.getPunishmentManager().getClaimingAdmin(target.getUniqueId());
                json.addProperty("pending_review", plugin.getPunishmentManager().hasPendingReview(target.getUniqueId()));
                json.addProperty("claiming_admin", claimer != null ? Bukkit.getOfflinePlayer(claimer).getName() : "None");

                // New fields
                String group = "None";
                try {
                    org.bukkit.plugin.RegisteredServiceProvider<net.milkbowl.vault.permission.Permission> rsp = Bukkit.getServer().getServicesManager().getRegistration(net.milkbowl.vault.permission.Permission.class);
                    if (rsp != null) {
                        group = rsp.getProvider().getPrimaryGroup(target);
                    }
                } catch (Exception ignored) {}
                json.addProperty("group", group);
                json.addProperty("world", target.getWorld().getName());
                json.addProperty("x", target.getLocation().getBlockX());
                json.addProperty("y", target.getLocation().getBlockY());
                json.addProperty("z", target.getLocation().getBlockZ());
                json.addProperty("health", (int) target.getHealth());
                json.addProperty("food", target.getFoodLevel());
                json.addProperty("gamemode", target.getGameMode().name());

                JsonObject violations = new JsonObject();
                data.violations.forEach(violations::addProperty);
                json.add("violations", violations);

                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class FreezeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player") || !json.has("freeze")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player or freeze action\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();
                boolean freeze = json.get("freeze").getAsBoolean();

                Bukkit.getScheduler().runTask(plugin, () -> {
                    Player target = Bukkit.getPlayer(playerName);
                    if (target == null) {
                        try {
                            sendResponse(exchange, 404, "{\"success\":false, \"message\":\"Player not online\"}");
                        } catch (Exception ignored) {}
                        return;
                    }

                    boolean currentlyFrozen = plugin.getHistoryAndFreezeManager().isFrozen(target.getUniqueId());
                    boolean success = false;
                    
                    if (freeze && !currentlyFrozen) {
                        success = plugin.getHistoryAndFreezeManager().freezePlayer(target);
                    } else if (!freeze && currentlyFrozen) {
                        success = plugin.getHistoryAndFreezeManager().unfreezePlayer(target);
                    } else {
                        success = true;
                    }

                    try {
                        sendResponse(exchange, 200, "{\"success\":" + success + ", \"message\":\"Player freeze state set to " + freeze + "\"}");
                    } catch (Exception ignored) {}
                });

            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class ApproveHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();
                
                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    Player target = Bukkit.getPlayer(playerName);
                    if (target == null) return false;

                    if (!plugin.getPunishmentManager().hasPendingReview(target.getUniqueId())) {
                        return false;
                    }

                    // Clear violations and cancel review (no Player admin available from REST)
                    dev.yourname.nexaac.data.PlayerData pData = plugin.getPlayerDataManager().getData(target);
                    if (pData != null) pData.clearAllViolations();
                    // Dispatch console approve to use existing command logic
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "nac approve " + target.getName());
                    return true;
                }).get();

                if (success) {
                    sendResponse(exchange, 200, "{\"success\":true, \"message\":\"Review approved via Discord\"}");
                } else {
                    sendResponse(exchange, 400, "{\"success\":false, \"message\":\"Player not online or no pending review\"}");
                }
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class KickHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();
                String reason = json.has("reason") ? json.get("reason").getAsString() : "Kicked via Discord";

                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    Player target = Bukkit.getPlayer(playerName);
                    if (target == null) return false;

                    target.kickPlayer("§8[§c§lNexaAC§8] §c" + reason);
                    return true;
                }).get();

                if (success) {
                    sendResponse(exchange, 200, "{\"success\":true, \"message\":\"Player kicked\"}");
                } else {
                    sendResponse(exchange, 404, "{\"success\":false, \"message\":\"Player not online\"}");
                }
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class BanHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();
                String duration = json.has("duration") ? json.get("duration").getAsString() : "30d";
                String reason = json.has("reason") ? json.get("reason").getAsString() : "Banned via Discord";

                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    Player target = Bukkit.getPlayer(playerName);
                    if (target == null) return false;

                    plugin.getPunishmentManager().executeBan(target, reason, duration, "Discord Admin");
                    return true;
                }).get();

                if (success) {
                    sendResponse(exchange, 200, "{\"success\":true, \"message\":\"Player banned\"}");
                } else {
                    sendResponse(exchange, 404, "{\"success\":false, \"message\":\"Player not online\"}");
                }
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class ClearHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();

                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    Player target = Bukkit.getPlayer(playerName);
                    if (target == null) return false;

                    dev.yourname.nexaac.data.PlayerData data = plugin.getPlayerDataManager().getData(target);
                    if (data != null) {
                        data.violations.clear();
                    }
                    return true;
                }).get();

                if (success) {
                    sendResponse(exchange, 200, "{\"success\":true, \"message\":\"Player violations cleared\"}");
                } else {
                    sendResponse(exchange, 404, "{\"success\":false, \"message\":\"Player not online\"}");
                }
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class UnbanHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("player")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player\"}");
                    return;
                }

                String playerName = json.get("player").getAsString();
                
                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    return plugin.getHistoryAndFreezeManager().unbanPlayer(playerName);
                }).get();

                if (success) {
                    sendResponse(exchange, 200, "{\"success\":true, \"message\":\"Player unbanned\"}");
                } else {
                    sendResponse(exchange, 404, "{\"success\":false, \"message\":\"Player not banned or not found\"}");
                }

            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class HistoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                String query = exchange.getRequestURI().getQuery();
                String targetName = "";
                if (query != null) {
                    for (String param : query.split("&")) {
                        String[] pair = param.split("=");
                        if (pair.length > 1 && pair[0].equalsIgnoreCase("player")) {
                            targetName = pair[1].trim();
                        }
                    }
                }

                if (targetName.isEmpty()) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player parameter\"}");
                    return;
                }

                String history = plugin.getBanHistoryManager().getHistory(targetName);
                if (history == null) {
                    sendResponse(exchange, 404, "{\"error\":\"No history found for player\"}");
                    return;
                }

                sendResponse(exchange, 200, history);
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"Internal server error\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class CommandHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("command")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing command\"}");
                    return;
                }

                String cmd = json.get("command").getAsString();

                Boolean success = Bukkit.getScheduler().callSyncMethod(plugin, () -> {
                    return Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
                }).get();

                sendResponse(exchange, 200, "{\"success\":" + success + ", \"message\":\"Command dispatched\"}");
            } catch (Exception e) {
                e.printStackTrace();
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private void sendResponse(HttpExchange exchange, int statusCode, String response) throws Exception {
        byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        OutputStream os = exchange.getResponseBody();
        os.write(bytes);
        os.close();
    }

    private class VerifyHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                
                String providedKey = json.has("key") ? json.get("key").getAsString() : "";
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                if (!json.has("code")) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing code\"}");
                    return;
                }

                String code = json.get("code").getAsString();
                String playerName = plugin.getPlayerByVerificationCode(code);

                if (playerName != null) {
                    sendResponse(exchange, 200, "{\"success\":true, \"player\":\"" + playerName + "\"}");
                } else {
                    sendResponse(exchange, 404, "{\"success\":false, \"error\":\"Invalid or expired code\"}");
                }
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class IsBannedHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }
                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }
                String query = exchange.getRequestURI().getQuery();
                String targetName = "";
                if (query != null) {
                    for (String param : query.split("&")) {
                        String[] pair = param.split("=");
                        if (pair.length > 1 && pair[0].equalsIgnoreCase("player")) {
                            targetName = pair[1].trim();
                        }
                    }
                }
                if (targetName.isEmpty()) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player parameter\"}");
                    return;
                }
                boolean isBanned = org.bukkit.Bukkit.getBanList(org.bukkit.BanList.Type.NAME).isBanned(targetName);
                JsonObject json = new JsonObject();
                json.addProperty("player", targetName);
                json.addProperty("banned", isBanned);
                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class PerformanceHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                JsonObject json = new JsonObject();
                Runtime runtime = Runtime.getRuntime();
                long maxMemory = runtime.maxMemory();
                long allocatedMemory = runtime.totalMemory();
                long freeMemory = runtime.freeMemory();
                long usedMemory = allocatedMemory - freeMemory;

                json.addProperty("max_memory", maxMemory);
                json.addProperty("allocated_memory", allocatedMemory);
                json.addProperty("used_memory", usedMemory);
                json.addProperty("free_memory", freeMemory + (maxMemory - allocatedMemory));
                
                double[] tps = Bukkit.getTPS();
                JsonArray tpsArr = new JsonArray();
                tpsArr.add(Math.min(20.0, Math.round(tps[0] * 100.0) / 100.0));
                tpsArr.add(Math.min(20.0, Math.round(tps[1] * 100.0) / 100.0));
                tpsArr.add(Math.min(20.0, Math.round(tps[2] * 100.0) / 100.0));
                json.add("tps", tpsArr);

                json.addProperty("cpu_cores", runtime.availableProcessors());
                json.addProperty("uptime", java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime());

                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }

    private class InventoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            try {
                if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendResponse(exchange, 405, "{\"error\":\"Method not allowed\"}");
                    return;
                }

                String providedKey = getApiKey(exchange);
                String expectedKey = plugin.getConfig().getString("api.key", "");
                if (expectedKey.isEmpty() || !expectedKey.equals(providedKey)) {
                    sendResponse(exchange, 401, "{\"error\":\"Unauthorized API Key\"}");
                    return;
                }

                String query = exchange.getRequestURI().getQuery();
                String targetName = "";
                if (query != null) {
                    for (String param : query.split("&")) {
                        String[] pair = param.split("=");
                        if (pair.length > 1 && pair[0].equalsIgnoreCase("player")) {
                            targetName = pair[1].trim();
                        }
                    }
                }

                if (targetName.isEmpty()) {
                    sendResponse(exchange, 400, "{\"error\":\"Missing player parameter\"}");
                    return;
                }

                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendResponse(exchange, 404, "{\"error\":\"Player not online\"}");
                    return;
                }

                JsonObject json = new JsonObject();
                json.addProperty("player", target.getName());

                JsonArray invItems = new JsonArray();
                org.bukkit.inventory.PlayerInventory inv = target.getInventory();
                for (int i = 0; i < inv.getSize(); i++) {
                    org.bukkit.inventory.ItemStack item = inv.getItem(i);
                    if (item != null && item.getType() != org.bukkit.Material.AIR) {
                        JsonObject it = new JsonObject();
                        it.addProperty("slot", i);
                        it.addProperty("type", item.getType().name());
                        it.addProperty("amount", item.getAmount());
                        invItems.add(it);
                    }
                }
                json.add("inventory", invItems);

                JsonArray ecItems = new JsonArray();
                org.bukkit.inventory.Inventory ec = target.getEnderChest();
                for (int i = 0; i < ec.getSize(); i++) {
                    org.bukkit.inventory.ItemStack item = ec.getItem(i);
                    if (item != null && item.getType() != org.bukkit.Material.AIR) {
                        JsonObject it = new JsonObject();
                        it.addProperty("slot", i);
                        it.addProperty("type", item.getType().name());
                        it.addProperty("amount", item.getAmount());
                        ecItems.add(it);
                    }
                }
                json.add("enderchest", ecItems);

                sendResponse(exchange, 200, json.toString());
            } catch (Exception e) {
                try {
                    sendResponse(exchange, 500, "{\"error\":\"" + e.getMessage() + "\"}");
                } catch (Exception ignored) {}
            }
        }
    }
}
