package dev.noahcode.nexaac.api;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import dev.noahcode.nexaac.manager.ReplayManager;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public class RestAPI {
    private static final long RATE_LIMIT_WINDOW_MS = 60_000L;
    private static final int RATE_LIMIT_PER_MINUTE = 60;
    private static final int FAILED_AUTH_LIMIT_PER_MINUTE = 10;
    private static final long FAILED_AUTH_BLOCK_MS = 5L * 60L * 1000L;
    private static final int MAX_REQUEST_BODY_BYTES = 16 * 1024;

    private final NexaAC plugin;
    private HttpServer server;
    private ThreadPoolExecutor executor;
    private final Map<String, Deque<Long>> ipRateLimits = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> tokenRateLimits = new ConcurrentHashMap<>();
    private final Map<String, Deque<Long>> failedAuthAttempts = new ConcurrentHashMap<>();
    private final Map<String, Long> blockedIps = new ConcurrentHashMap<>();

    public RestAPI(NexaAC plugin) {
        this.plugin = plugin;
    }

    public void start() {
        if (!plugin.getConfig().getBoolean("api.enabled", true)) return;

        int port = plugin.getConfig().getInt("api.port", 8080);
        String bindAddress = plugin.getConfig().getString("api.bind-address", "127.0.0.1");
        try {
            server = HttpServer.create(new InetSocketAddress(bindAddress, port), 0);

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
            plugin.getLogger().info("REST API started on " + bindAddress + ":" + port);
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to start REST API: " + e.getMessage());
        }
    }

    public void stop() {
        if (server != null) server.stop(0);
        if (executor != null) {
            executor.shutdown();
            try {
                if (!executor.awaitTermination(5, TimeUnit.SECONDS)) executor.shutdownNow();
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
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

    private boolean isAuthorized(String providedKey) {
        String expectedKey = plugin.getConfig().getString("api.key", "");
        if (expectedKey.isEmpty() || providedKey.isEmpty()) return false;
        byte[] expectedBytes = expectedKey.getBytes(StandardCharsets.UTF_8);
        byte[] providedBytes = providedKey.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expectedBytes, providedBytes);
    }

    private String getIp(HttpExchange exchange) {
        return exchange.getRemoteAddress().getAddress().getHostAddress();
    }

    private boolean checkRateLimit(Map<String, Deque<Long>> bucket, String key, int limit, long windowMs) {
        if (bucket.size() > 10_000) {
            bucket.clear();
        }
        long now = System.currentTimeMillis();
        Deque<Long> requests = bucket.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (requests) {
            while (!requests.isEmpty() && now - requests.peekFirst() > windowMs) {
                requests.pollFirst();
            }
            if (requests.size() >= limit) {
                return true;
            }
            requests.addLast(now);
            if (requests.isEmpty()) {
                bucket.remove(key);
            }
            return false;
        }
    }

    private boolean checkIpFlood(HttpExchange exchange) {
        String ip = getIp(exchange);
        if (checkRateLimit(ipRateLimits, ip, RATE_LIMIT_PER_MINUTE, RATE_LIMIT_WINDOW_MS)) {
            sendError(exchange, 429, "Too many requests");
            return true;
        }
        return false;
    }

    private boolean isIpBlocked(String ip) {
        Long until = blockedIps.get(ip);
        if (until == null) return false;
        if (until < System.currentTimeMillis()) {
            blockedIps.remove(ip);
            return false;
        }
        return true;
    }

    private boolean checkAuthBlock(HttpExchange exchange) {
        String ip = getIp(exchange);
        if (!isIpBlocked(ip)) return false;
        sendError(exchange, 429, "Too many failed authentication attempts. Try again later.");
        return true;
    }

    private boolean registerFailedAuth(HttpExchange exchange) {
        String ip = getIp(exchange);
        if (checkRateLimit(failedAuthAttempts, ip, FAILED_AUTH_LIMIT_PER_MINUTE, RATE_LIMIT_WINDOW_MS)) {
            blockedIps.put(ip, System.currentTimeMillis() + FAILED_AUTH_BLOCK_MS);
            failedAuthAttempts.remove(ip);
            return true;
        }
        return false;
    }

    private boolean requireApiAuth(HttpExchange exchange, String token) {
        if (checkIpFlood(exchange)) return false;
        if (checkAuthBlock(exchange)) return false;

        if (!isAuthorized(token)) {
            boolean blocked = registerFailedAuth(exchange);
            logAudit(exchange, token, blocked ? 429 : 401, "Auth failure");
            sendError(exchange, blocked ? 429 : 401, blocked ? "Too many failed authentication attempts. Try again later." : "Unauthorized");
            return false;
        }

        if (!token.isEmpty() && checkRateLimit(tokenRateLimits, token, RATE_LIMIT_PER_MINUTE, RATE_LIMIT_WINDOW_MS)) {
            sendError(exchange, 429, "Too many requests for this token");
            return false;
        }

        return true;
    }

    private void logAudit(HttpExchange exchange, String token, int status, String details) {
        String ip = getIp(exchange);
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();
        String who = token.isEmpty() ? "Unauthenticated" : "Staff-Token";
        plugin.getLogger().info(String.format("[REST API AUDIT] IP: %s | Who: %s | %s %s | Response: %d | Info: %s",
                ip, who, method, path, status, details));
    }

    private void sendJson(HttpExchange exchange, int status, String responseBody) {
        try {
            String allowedOrigin = plugin.getConfig().getString("api.dashboard-url", "");
            if (allowedOrigin != null && !allowedOrigin.isBlank()) {
                exchange.getResponseHeaders().set("Access-Control-Allow-Origin", allowedOrigin);
            }
            exchange.getResponseHeaders().set("Access-Control-Allow-Methods", "GET, POST, OPTIONS");
            exchange.getResponseHeaders().set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Dashboard-Secret");
            exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");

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

    private void sendError(HttpExchange exchange, int status, String errorMsg) {
        JsonObject json = new JsonObject();
        json.addProperty("error", errorMsg);
        json.addProperty("status", status);
        sendJson(exchange, status, json.toString());
    }

    private int getPage(String query) {
        if (query == null) return 1;
        for (String param : query.split("&")) {
            String[] pair = param.split("=");
            if (pair.length > 1 && pair[0].equalsIgnoreCase("page")) {
                try {
                    return Math.max(1, Integer.parseInt(pair[1]));
                } catch (Exception ignored) {
                }
            }
        }
        return 1;
    }

    private int getLimit(String query) {
        if (query == null) return 20;
        for (String param : query.split("&")) {
            String[] pair = param.split("=");
            if (pair.length > 1 && pair[0].equalsIgnoreCase("limit")) {
                try {
                    return Math.max(1, Math.min(100, Integer.parseInt(pair[1])));
                } catch (Exception ignored) {
                }
            }
        }
        return 20;
    }

    private String getQueryValue(String query, String key) {
        if (query == null) return "";
        for (String param : query.split("&")) {
            String[] pair = param.split("=", 2);
            if (pair.length > 1 && pair[0].equalsIgnoreCase(key)) {
                return pair[1].trim();
            }
        }
        return "";
    }

    private JsonObject parseJsonBody(HttpExchange exchange) {
        try {
            String body = readLimitedBody(exchange, MAX_REQUEST_BODY_BYTES);
            try {
                return JsonParser.parseString(body).getAsJsonObject();
            } catch (Exception e) {
                sendError(exchange, 400, "Malformed JSON body");
                return null;
            }
        } catch (BodyTooLargeException e) {
            sendError(exchange, 413, "Request body too large");
        } catch (Exception e) {
            sendError(exchange, 400, "Invalid request body");
        }
        return null;
    }

    private String readLimitedBody(HttpExchange exchange, int limitBytes) throws Exception {
        try (InputStream in = exchange.getRequestBody(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) != -1) {
                total += read;
                if (total > limitBytes) {
                    throw new BodyTooLargeException();
                }
                out.write(buffer, 0, read);
            }
            return out.toString(StandardCharsets.UTF_8);
        }
    }

    private <T> T callSync(Callable<T> callable) throws Exception {
        return Bukkit.getScheduler().callSyncMethod(plugin, callable).get(2, TimeUnit.SECONDS);
    }

    private boolean containsControlChars(String input) {
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\n' || c == '\r') return true;
            if (Character.isISOControl(c) && c != '\t') return true;
        }
        return false;
    }

    private class StatsHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                JsonObject json = callSync(() -> {
                    JsonObject obj = new JsonObject();
                    obj.addProperty("online_players", Bukkit.getOnlinePlayers().size());
                    obj.addProperty("active_checks", plugin.getCheckManager().getCheckCount());
                    obj.addProperty("pending_reviews", plugin.getPunishmentManager().getPendingReviews().size());
                    obj.addProperty("frozen_players", plugin.getHistoryAndFreezeManager().getFrozenPlayers().size());
                    return obj;
                });
                logAudit(exchange, token, 200, "Fetched server stats");
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class PlayersHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String query = exchange.getRequestURI().getQuery();
                int page = getPage(query);
                int limit = getLimit(query);

                JsonObject json = callSync(() -> {
                    List<String> players = new ArrayList<>();
                    for (Player player : Bukkit.getOnlinePlayers()) {
                        players.add(player.getName());
                    }
                    int total = players.size();
                    int start = (page - 1) * limit;
                    int end = Math.min(start + limit, total);

                    JsonArray arr = new JsonArray();
                    if (start < total) {
                        for (int i = start; i < end; i++) arr.add(players.get(i));
                    }

                    JsonObject obj = new JsonObject();
                    obj.add("players", arr);
                    obj.addProperty("page", page);
                    obj.addProperty("limit", limit);
                    obj.addProperty("total", total);
                    return obj;
                });

                logAudit(exchange, token, 200, "Fetched online players page " + page);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class PlayerHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String targetName = getQueryValue(exchange.getRequestURI().getQuery(), "player");
                if (targetName.isEmpty()) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                JsonObject json = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return null;
                    PlayerData data = plugin.getPlayerDataManager().getDataIfPresent(target.getUniqueId());
                    if (data == null) return null;
                    JsonObject obj = new JsonObject();
                    obj.addProperty("player", target.getName());
                    obj.addProperty("uuid", target.getUniqueId().toString());
                    obj.addProperty("ping", target.getPing());
                    obj.addProperty("total_violations", data.getTotalViolations());
                    return obj;
                });

                if (json == null) {
                    sendError(exchange, 404, "Player not online");
                    return;
                }

                logAudit(exchange, token, 200, "Fetched data for player: " + targetName);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class FreezeHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            boolean freeze = json.has("freeze") && json.get("freeze").getAsBoolean();

            try {
                Boolean success = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return false;
                    if (freeze) {
                        plugin.getHistoryAndFreezeManager().freezePlayer(target);
                    } else {
                        plugin.getHistoryAndFreezeManager().unfreezePlayer(target);
                    }
                    return true;
                });

                if (!success) {
                    sendError(exchange, 404, "Player not online");
                    return;
                }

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

    private class ApproveHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            try {
                Boolean success = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return null;
                    return plugin.getPunishmentManager().approvePlayer(target.getUniqueId(), null);
                });
                if (success == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }
                logAudit(exchange, token, 200, "Approved review for suspect " + targetName);
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class KickHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            String reason = json.has("reason") ? json.get("reason").getAsString() : "Kicked by Admin via API";

            try {
                Boolean success = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return false;
                    target.kickPlayer(reason);
                    return true;
                });
                if (!success) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }
                logAudit(exchange, token, 200, "Kicked player: " + targetName + " Reason: " + reason);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class BanHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            String duration = json.has("duration") ? json.get("duration").getAsString() : "30d";
            String reason = json.has("reason") ? json.get("reason").getAsString() : "Banned by Admin via API";

            try {
                Boolean success = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return false;
                    plugin.getPunishmentManager().executeBan(target, reason, duration, "API-Console");
                    return true;
                });
                if (!success) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }
                logAudit(exchange, token, 200, "Banned player: " + targetName + " for " + duration + " Reason: " + reason);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class ClearHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            try {
                Boolean success = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return false;
                    PlayerData data = plugin.getPlayerDataManager().getDataIfPresent(target.getUniqueId());
                    if (data == null) return false;
                    data.clearAllViolations();
                    return true;
                });
                if (!success) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }
                logAudit(exchange, token, 200, "Cleared all violations for player " + targetName);
                JsonObject res = new JsonObject();
                res.addProperty("success", true);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class UnbanHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("player")) {
                sendError(exchange, 400, "Missing player parameter");
                return;
            }

            String targetName = json.get("player").getAsString();
            try {
                Boolean success = callSync(() -> plugin.getHistoryAndFreezeManager().unbanPlayer(targetName));
                logAudit(exchange, token, 200, "Unbanned player: " + targetName + " Success: " + success);
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class HistoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String targetName = getQueryValue(exchange.getRequestURI().getQuery(), "player");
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

    private class CommandHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            if (!plugin.getConfig().getBoolean("api.allow-command-endpoint", false)) {
                logAudit(exchange, token, 403, "Command endpoint disabled");
                sendError(exchange, 403, "Command endpoint disabled");
                return;
            }
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("command")) {
                sendError(exchange, 400, "Missing command parameter");
                return;
            }

            String command = json.get("command").getAsString();
            if (command.isBlank() || containsControlChars(command)) {
                logAudit(exchange, token, 403, "Rejected command with control characters");
                sendError(exchange, 403, "Command rejected");
                return;
            }

            List<String> allowlist = plugin.getConfig().getStringList("api.command-allowlist");
            boolean allowed = false;
            for (String prefix : allowlist) {
                if (!prefix.isBlank() && command.toLowerCase().startsWith(prefix.toLowerCase())) {
                    allowed = true;
                    break;
                }
            }
            if (!allowed) {
                logAudit(exchange, token, 403, "Rejected non-allowlisted command: " + command);
                sendError(exchange, 403, "Command prefix is not allowlisted");
                return;
            }

            try {
                callSync(() -> {
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
                    return null;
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

    private class VerifyHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            if (checkIpFlood(exchange)) return;
            if (checkAuthBlock(exchange)) return;

            String secret = exchange.getRequestHeaders().getFirst("X-Dashboard-Secret");
            String expected = plugin.getConfig().getString("api.dashboard-secret", "");
            boolean defaultSecret = expected == null || expected.isBlank() || "CHANGE_ME_SECURE_SECRET".equalsIgnoreCase(expected.trim());
            if (defaultSecret) {
                logAudit(exchange, "", 503, "Verify disabled due to default dashboard secret");
                sendError(exchange, 503, "Dashboard secret not configured");
                return;
            }

            if (secret == null || !MessageDigest.isEqual(secret.getBytes(StandardCharsets.UTF_8), expected.getBytes(StandardCharsets.UTF_8))) {
                boolean blocked = registerFailedAuth(exchange);
                logAudit(exchange, "", blocked ? 429 : 401, "Verify dashboard-secret unauthorized");
                sendError(exchange, blocked ? 429 : 401, blocked ? "Too many failed authentication attempts. Try again later." : "Unauthorized Secret");
                return;
            }

            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendError(exchange, 405, "Method not allowed");
                return;
            }

            JsonObject json = parseJsonBody(exchange);
            if (json == null) return;
            if (!json.has("code")) {
                sendError(exchange, 400, "Missing code parameter");
                return;
            }

            String code = json.get("code").getAsString();
            String targetName = json.has("name") ? json.get("name").getAsString() : "";

            try {
                Boolean success = callSync(() -> plugin.getHistoryAndFreezeManager().verifyCode(code, targetName));
                logAudit(exchange, "Dashboard-Server", 200, "Verify code used. Success: " + success);
                JsonObject res = new JsonObject();
                res.addProperty("success", success);
                sendJson(exchange, 200, res.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class IsBannedHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String targetName = getQueryValue(exchange.getRequestURI().getQuery(), "player");
                if (targetName.isEmpty()) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                Boolean banned = callSync(() -> Bukkit.getBanList(org.bukkit.BanList.Type.NAME).isBanned(targetName));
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

    private class PerformanceHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                JsonObject json = callSync(() -> {
                    JsonObject obj = new JsonObject();
                    double tps = 20.0;
                    try {
                        tps = Bukkit.getTPS()[0];
                    } catch (Exception ignored) {
                    }
                    obj.addProperty("tps", Math.min(20.0, Math.round(tps * 100.0) / 100.0));
                    obj.addProperty("free_memory_mb", Runtime.getRuntime().freeMemory() / (1024 * 1024));
                    obj.addProperty("total_memory_mb", Runtime.getRuntime().totalMemory() / (1024 * 1024));
                    return obj;
                });

                logAudit(exchange, token, 200, "Fetched performance stats");
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class InventoryHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String targetName = getQueryValue(exchange.getRequestURI().getQuery(), "player");
                if (targetName.isEmpty()) {
                    sendError(exchange, 400, "Missing player parameter");
                    return;
                }

                JsonObject json = callSync(() -> {
                    Player target = Bukkit.getPlayer(targetName);
                    if (target == null) return null;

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

                    JsonObject obj = new JsonObject();
                    obj.addProperty("player", target.getName());
                    obj.add("inventory", invItems);
                    return obj;
                });

                if (json == null) {
                    sendError(exchange, 404, "Player offline");
                    return;
                }

                logAudit(exchange, token, 200, "Fetched inventory spy for " + targetName);
                sendJson(exchange, 200, json.toString());
            } catch (Exception e) {
                sendError(exchange, 500, "Internal Server Error");
            }
        }
    }

    private class ReplaysHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) {
            String token = getApiKey(exchange);
            if (!requireApiAuth(exchange, token)) return;
            try {
                String path = exchange.getRequestURI().getPath();
                String[] parts = path.split("/");

                if (parts.length <= 3) {
                    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                        sendError(exchange, 405, "Method not allowed");
                        return;
                    }

                    String query = exchange.getRequestURI().getQuery();
                    int page = getPage(query);
                    int limit = getLimit(query);

                    String filterPlayer = getQueryValue(query, "player").toLowerCase();
                    String filterCheck = getQueryValue(query, "check").toLowerCase();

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
                        for (int i = start; i < end; i++) resultArr.add(filtered.get(i));
                    }

                    JsonObject json = new JsonObject();
                    json.add("replays", resultArr);
                    json.addProperty("page", page);
                    json.addProperty("limit", limit);
                    json.addProperty("total", total);

                    logAudit(exchange, token, 200, "Fetched replays list page " + page);
                    sendJson(exchange, 200, json.toString());
                } else {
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

    private static class BodyTooLargeException extends Exception {
    }
}
