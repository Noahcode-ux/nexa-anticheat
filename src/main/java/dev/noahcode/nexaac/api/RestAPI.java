package dev.noahcode.nexaac.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.manager.ReplayManager;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonArray;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.LinkedBlockingQueue;

public class RestAPI {
    private final NexaAC plugin;
    private HttpServer server;
    private ThreadPoolExecutor executor;
    private final Map<String, List<Long>> rateLimits = new ConcurrentHashMap<>();

    /**
     * Creates the REST API for the specified plugin.
     *
     * @param plugin the plugin instance used by the REST API
     */
    public RestAPI(NexaAC plugin) {
        this.plugin = plugin;
    }

    /**
     * Starts the embedded REST API on the configured port when the API is enabled.
     *
     * <p>If startup fails, the error is logged and the server remains unavailable.</p>
     */
    public void start() {
        if (!plugin.getConfig().getBoolean("api.enabled", true)) return;
        
        int port = plugin.getConfig().getInt("api.port", 8080);
        try {
            server = HttpServer.create(new InetSocketAddress(port), 0);
            
            // Map context handlers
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
            server.createContext("/api/replays", new ReplaysHandler());

            executor = new ThreadPoolExecutor(
                4, 8, 60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(100),
                new ThreadPoolExecutor.CallerRunsPolicy()
            );
            executor.allowCoreThreadTimeOut(true);
            server.setExecutor(executor);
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
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
            }
        }
    }

    private String getApiKey(HttpExchange exchange) {
        String auth = exchange.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        return "";
    }

    /**
     * Determines whether the provided API key matches the configured API key.
     *
     * @param providedKey the API key supplied with the request
     * @return {@code true} if both keys are present and equal, {@code false} otherwise
     */
    private boolean isAuthorized(String providedKey) {
        String expectedKey = plugin.getConfig().getString("api.key", "");
        if (expectedKey.isEmpty() || providedKey.isEmpty()) {
            return false;
        }
        byte[] expectedBytes = expectedKey.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = providedKey.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    /**
     * Determines whether the request exceeds the per-key request limit.
     *
     * @param exchange the HTTP exchange used to identify unauthenticated requests by client IP
     * @param token    the authentication token used to identify authenticated requests
     * @return {@code true} if the key has made at least 60 requests within the last minute, {@code false} otherwise
     */
    private boolean checkRateLimit(HttpExchange exchange, String token) {
        String ip = exchange.getRemoteAddress().getAddress().getHostAddress();
        String key = token.isEmpty() ? ip : token;
        long now = System.currentTimeMillis();
        List<Long> requests = rateLimits.computeIfAbsent(key, k -> new ArrayList<>());

        synchronized (requests) {
            requests.removeIf(time -> now - time > 60000);
            // 60 requests per minute limit
            if (requests.size() >= 60) {
                return true;
            }
            requests.add(now);
        }
        return false;
    }

    /**
     * Records an audit entry for a REST API request.
     *
     * @param exchange the HTTP exchange containing the request details
     * @param token    the authentication token associated with the request
     * @param status   the HTTP response status
     * @param details  additional information about the request outcome
     */
    private void logAudit(HttpExchange exchange, String token, int status, String details) {
        String ip = exchange.getRemoteAddress().getAddress().getHostAddress();
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String who = token.isEmpty() ? "Unauthenticated" : "Staff-Token";
        plugin.getLogger().info(String.format("[REST API AUDIT] IP: %s | Who: %s | %s %s | Response: %d | Info: %s",
            ip, who, method, path, status, details));
    }

    /**
     * Sends a JSON response with configured CORS headers.
     *
     * @param exchange the HTTP exchange receiving the response
     * @param status the HTTP response status
     * @param responseBody the JSON response content
     */
    private void sendJson(HttpExchange exchange, int status, String responseBody) {
        try {
            // Apply secure CORS lock from config
            String allowedOrigin = plugin.getConfig().getString("api.dashboard-url", "*");
            exchange.getResponseHeaders().set("Access-Control-Allow-Origin", allowedOrigin);
            exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization");
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");

            if ("OPTIONS".equalsIgnoreCase(exchange.getRequestMethod())) {
                exchange.sendResponseHeaders(204, -1);
                return;
            }

            byte[] bytes = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Error sending REST API response: " + e.getMessage());
        }
    }

    /**
     * Sends a JSON error response with the specified status and message.
     *
     * @param exchange the HTTP exchange receiving the response
     * @param status   the HTTP status code
     * @param errorMsg the error message
     */
    private void sendError(HttpExchange exchange, int status, String errorMsg) {
        JsonObject json = new JsonObject();
        json.addProperty("error", errorMsg);
        json.addProperty("status", status);
        sendJson(exchange, status, json.toString());
    }

    /**
     * Extracts the requested page number from a query string.
     *
     * @param query the URL query string
     * @return the parsed page number, with a minimum value of {@code 1}
     */
    private int getPage(String query) {
        if (query == null) return 1;
        for (String param : query.split("&")) {
            String[] pair = param.split("=");
            if (pair.length > 1 && pair[0].equalsIgnoreCase("page")) {
                try { return Math.max(1, Integer.parseInt(pair[1])); } catch (Exception ignored) {}
            }
        }
        return 1;
    }

    /**
     * Extracts the requested page size from a query string.
     *
     * @param query the query string containing an optional {@code limit} parameter
     * @return a page size between 1 and 100, or 20 when the parameter is absent or invalid
     */
    private int getLimit(String query) {
        if (query == null) return 20;
        for (String param : query.split("&")) {
            String[] pair = param.split("=");
            if (pair.length > 1 && pair[0].equalsIgnoreCase("limit")) {
                try { return Math.max(1, Math.min(100, Integer.parseInt(pair[1]))); } catch (Exception ignored) {}
            }
        }
        return 20;
    }

    // --- Stats EndPoint ---
    private class StatsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                JsonObject json = new JsonObject();
                json.addProperty("online_players", Bukkit.getOnlinePlayers().size());
                json.addProperty("active_checks", plugin.getCheckManager().getCheckCount());
                json.addProperty("pending_reviews", plugin.getPunishmentManager().getPendingReviews().size());
                json.addProperty("frozen_players", plugin.getHistoryAndFreezeManager().getFrozenPlayers().size());

                logAudit(exchange, token, 200, "Fetched server stats");
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Players EndPoint (Paginated) ---
    private class PlayersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                String query = exchange.getRequestURI().getQuery();
                int page = getPage(query);
                int limit = getLimit(query);

                List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
                int total = players.size();
                int start = (page - 1) * limit;
                int end = Math.min(start + limit, total);

                JsonArray arr = new JsonArray();
                if (start < total) {
                    for (int i = start; i < end; i++) {
                        arr.add(players.get(i).getName());
                    }
                }

                JsonObject json = new JsonObject();
                json.add("players", arr);
                json.addProperty("page", page);
                json.addProperty("limit", limit);
                json.addProperty("total", total);

                logAudit(exchange, token, 200, "Fetched online players page " + page);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Player EndPoint ---
    private class PlayerHandler implements HttpHandler {
        /**
         * Handles authenticated requests by returning summary data for an online player.
         *
         * @return the player's name, UUID, ping, and total violation count
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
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
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player not online");
                    return;
                }

                PlayerData data = plugin.getPlayerDataManager().getData(target);
                JsonObject json = new JsonObject();
                json.addProperty("player", target.getName());
                json.addProperty("uuid", target.getUniqueId().toString());
                json.addProperty("ping", target.getPing());
                json.addProperty("total_violations", data.getTotalViolations());

                logAudit(exchange, token, 200, "Fetched data for player: " + targetName);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Freeze EndPoint ---
    private class FreezeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player not online");
                    return;
                }

                boolean freeze = json.has("freeze") && json.get("freeze").getAsBoolean();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (freeze) {
                        plugin.getHistoryAndFreezeManager().freezePlayer(target);
                    } else {
                        plugin.getHistoryAndFreezeManager().unfreezePlayer(target);
                    }
                });

                logAudit(exchange, token, 200, (freeze ? "Froze " : "Unfroze ") + targetName);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                res.addProperty("status", freeze ? "frozen" : "unfrozen");
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Approve EndPoint ---
    private class ApproveHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                boolean success = plugin.getPunishmentManager().approvePlayer(target.getUniqueId(), null);
                logAudit(exchange, token, 200, "Approved review for suspect " + targetName);
                
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Kick EndPoint ---
    private class KickHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                String reason = json.has("reason") ? json.get("reason").getAsString() : "Kicked by Admin via API";
                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                Bukkit.getScheduler().runTask(plugin, () -> target.kickPlayer(reason));
                logAudit(exchange, token, 200, "Kicked player: " + targetName + " Reason: " + reason);
                
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Ban EndPoint ---
    private class BanHandler implements HttpHandler {
        /**
         * Handles authenticated API requests to ban an online player.
         *
         * @param exchange the HTTP exchange containing the request and response
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                String duration = json.has("duration") ? json.get("duration").getAsString() : "30d";
                String reason = json.has("reason") ? json.get("reason").getAsString() : "Banned by Admin via API";

                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                Bukkit.getScheduler().runTask(plugin, () -> {
                    plugin.getPunishmentManager().executeBan(target, reason, duration, "API-Console");
                });

                logAudit(exchange, token, 200, "Banned player: " + targetName + " for " + duration + " Reason: " + reason);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Clear EndPoint ---
    private class ClearHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                PlayerData data = plugin.getPlayerDataManager().getData(target);
                data.clearAllViolations();

                logAudit(exchange, token, 200, "Cleared all violations for player " + targetName);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Unban EndPoint ---
    private class UnbanHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("player")) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String targetName = json.get("player").getAsString();
                boolean success = plugin.getHistoryAndFreezeManager().unbanPlayer(targetName);

                logAudit(exchange, token, 200, "Unbanned player: " + targetName + " Success: " + success);
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- History EndPoint (Paginated) ---
    private class HistoryHandler implements HttpHandler {
        /**
         * Handles authenticated requests to retrieve a player's ban history.
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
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
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                String history = plugin.getBanHistoryManager().getHistory(targetName);
                if (history == null) {
                    sendError(exchange, 404, "No history found for player");
                    return;
                }

                logAudit(exchange, token, 200, "Fetched ban history for: " + targetName);
                sendJson(exchange, 200, history);
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Command EndPoint ---
    private class CommandHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("command")) {
                    sendError(exchange, 400, "Missing command parameter");
                    return;
                }

                String command = json.get("command").getAsString();
                Bukkit.getScheduler().runTask(plugin, () -> {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                });

                logAudit(exchange, token, 200, "Executed console command: " + command);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Verify EndPoint ---
    private class VerifyHandler implements HttpHandler {
        /**
         * Verifies a dashboard code for an optional player name using the dashboard secret.
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            String secret = exchange.getRequestHeaders().getFirst("X-Dashboard-Secret");
            String expected = plugin.getConfig().getString("api.dashboard-secret", "");
            if (secret == null || expected.isEmpty() || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
                logAudit(exchange, "", 401, "Verify dashboard-secret unauthorized");
                sendError(exchange, 401, "Unauthorized Secret");
                return;
            }

            try {
                if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                    sendError(exchange, 405, "Method not allowed");
                    return;
                }

                InputStreamReader isr = new InputStreamReader(exchange.getRequestBody(), StandardCharsets.UTF_8);
                JsonObject json = JsonParser.parseReader(isr).getAsJsonObject();
                if (!json.has("code")) {
                    sendError(exchange, 400, "Missing code parameter");
                    return;
                }

                String code = json.get("code").getAsString();
                String targetName = json.has("name") ? json.get("name").getAsString() : "";
                
                boolean success = plugin.getHistoryAndFreezeManager().verifyCode(code, targetName);

                logAudit(exchange, "Dashboard-Server", 200, "Verify code: " + code + " Success: " + success);
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- IsBanned EndPoint ---
    private class IsBannedHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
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
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                boolean banned = Bukkit.getOfflinePlayer(targetName).isBanned();
                logAudit(exchange, token, 200, "Checked ban status for " + targetName);
                JsonObject res = new JsonObject();
                res.addProperty("player", targetName);
                res.addProperty("banned", banned);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Performance EndPoint ---
    private class PerformanceHandler implements HttpHandler {
        /**
         * Handles authenticated requests by returning current server performance metrics.
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                JsonObject json = new JsonObject();
                double tps = 20.0;
                try {
                    tps = Bukkit.getTPS()[0];
                } catch (Exception ignored) {}
                json.addProperty("tps", Math.min(20.0, Math.round(tps * 100.0) / 100.0));
                json.addProperty("free_memory_mb", Runtime.getRuntime().freeMemory() / (1024 * 1024));
                json.addProperty("total_memory_mb", Runtime.getRuntime().totalMemory() / (1024 * 1024));

                logAudit(exchange, token, 200, "Fetched performance stats");
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Inventory EndPoint ---
    private class InventoryHandler implements HttpHandler {
        /**
         * Returns the inventory contents of an online player.
         *
         * @return the player's name and non-empty inventory slots, including each item's slot, material, and amount
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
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
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                Player target = Bukkit.getPlayer(targetName);
                if (target == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                JsonArray invItems = new JsonArray();
                for (int i = 0; i < target.getInventory().getSize(); i++) {
                    ItemStack item = target.getInventory().getItem(i);
                    if (item != null && item.getType() != Material.AIR) {
                        JsonObject io = new JsonObject();
                        io.addProperty("slot", i);
                        io.addProperty("material", item.getType().name());
                        io.addProperty("amount", item.getAmount());
                        invItems.add(io);
                    }
                }

                JsonObject json = new JsonObject();
                json.addProperty("player", target.getName());
                json.add("inventory", invItems);

                logAudit(exchange, token, 200, "Fetched inventory spy for " + targetName);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    // --- Replays EndPoint (Paginated & Filterable) ---
    private class ReplaysHandler implements HttpHandler {
        /**
         * Handles authenticated requests to list replays or retrieve the frames for a specific replay.
         */
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (checkRateLimit(exchange, token)) {
                sendError(exchange, 429, "Too many requests");
                return;
            }
            if (!isAuthorized(token)) {
                logAudit(exchange, token, 401, "Auth failure");
                sendError(exchange, 401, "Unauthorized");
                return;
            }
            try {
                String path = exchange.getRequestURI().getPath();
                String[] parts = path.split("/");
                
                // If path is exactly /api/replays or /api/replays/ (list)
                if (parts.length <= 3) {
                    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                        sendError(exchange, 405, "Method not allowed");
                        return;
                    }

                    String query = exchange.getRequestURI().getQuery();
                    int page = getPage(query);
                    int limit = getLimit(query);

                    // Filters
                    String filterPlayer = "";
                    String filterCheck = "";
                    if (query != null) {
                        for (String param : query.split("&")) {
                            String[] pair = param.split("=");
                            if (pair.length > 1) {
                                if (pair[0].equalsIgnoreCase("player")) filterPlayer = pair[1].trim().toLowerCase();
                                if (pair[0].equalsIgnoreCase("check")) filterCheck = pair[1].trim().toLowerCase();
                            }
                        }
                    }

                    JsonArray allReplays = plugin.getReplayManager().getReplaysList();
                    List<JsonObject> filtered = new ArrayList<>();
                    for (int i = 0; i < allReplays.size(); i++) {
                        JsonObject obj = allReplays.get(i).getAsJsonObject();
                        if (!filterPlayer.isEmpty() && !obj.get("player").getAsString().toLowerCase().contains(filterPlayer)) continue;
                        if (!filterCheck.isEmpty() && !obj.get("check").getAsString().toLowerCase().contains(filterCheck)) continue;
                        filtered.add(obj);
                    }

                    int total = filtered.size();
                    int start = (page - 1) * limit;
                    int end = Math.min(start + limit, total);

                    JsonArray resultArr = new JsonArray();
                    if (start < total) {
                        for (int i = start; i < end; i++) {
                            resultArr.add(filtered.get(i));
                        }
                    }

                    JsonObject json = new JsonObject();
                    json.add("replays", resultArr);
                    json.addProperty("page", page);
                    json.addProperty("limit", limit);
                    json.addProperty("total", total);

                    logAudit(exchange, token, 200, "Fetched replays list page " + page);
                    sendJson(exchange, 200, json.toString());
                } else {
                    // It is a specific replay request: GET /api/replays/<flagId>
                    String flagId = parts[3].trim();
                    List<ReplayManager.ReplayFrame> frames = plugin.getReplayManager().loadReplayFrames(flagId);
                    if (frames == null) {
                        sendError(exchange, 404, "Replay not found");
                        return;
                    }

                    JsonObject metadata = new JsonObject();
                    JsonArray list = plugin.getReplayManager().getReplaysList();
                    for (int i = 0; i < list.size(); i++) {
                        JsonObject obj = list.get(i).getAsJsonObject();
                        if (obj.get("flagId").getAsString().equalsIgnoreCase(flagId)) {
                            metadata = obj;
                            break;
                        }
                    }

                    JsonArray framesArr = new JsonArray();
                    for (ReplayManager.ReplayFrame frame : frames) {
                        JsonObject fo = new JsonObject();
                        fo.addProperty("timestamp", frame.timestamp);
                        fo.addProperty("x", frame.x);
                        fo.addProperty("y", frame.y);
                        fo.addProperty("z", frame.z);
                        fo.addProperty("yaw", frame.yaw);
                        fo.addProperty("pitch", frame.pitch);
                        fo.addProperty("vx", frame.vx);
                        fo.addProperty("vy", frame.vy);
                        fo.addProperty("vz", frame.vz);
                        fo.addProperty("onGround", frame.onGround);
                        fo.addProperty("heldItem", frame.heldItem);
                        fo.addProperty("eventMask", frame.eventMask);
                        
                        if (frame.entities != null && !frame.entities.isEmpty()) {
                            JsonArray entArr = new JsonArray();
                            for (ReplayManager.EntitySnapshot e : frame.entities) {
                                JsonObject eo = new JsonObject();
                                eo.addProperty("id", e.id);
                                eo.addProperty("type", e.type);
                                eo.addProperty("dx", e.dx);
                                eo.addProperty("dy", e.dy);
                                eo.addProperty("dz", e.dz);
                                entArr.add(eo);
                            }
                            fo.add("entities", entArr);
                        }
                        framesArr.add(fo);
                    }

                    JsonObject response = new JsonObject();
                    response.add("metadata", metadata);
                    response.add("frames", framesArr);

                    logAudit(exchange, token, 200, "Fetched full replay frames for: " + flagId);
                    sendJson(exchange, 200, response.toString());
                }
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }
}
