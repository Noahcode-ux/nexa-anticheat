package dev.noahcode.nexaac.manager;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.noahcode.nexaac.NexaAC;
import dev.noahcode.nexaac.data.PlayerData;
import org.bukkit.entity.Player;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * Saves violation snapshots as JSON files to plugins/NexaAC/ban-history/
 * when a player gets banned. Provides lookup for the Discord bot REST API.
 */
public class BanHistoryManager {

    private final NexaAC plugin;
    private final File historyDir;
    private final Gson gson;

    public BanHistoryManager(NexaAC plugin) {
        this.plugin = plugin;
        this.historyDir = new File(plugin.getDataFolder(), "ban-history");
        if (!historyDir.exists()) {
            historyDir.mkdirs();
        }
        this.gson = new GsonBuilder().setPrettyPrinting().create();
    }

    /**
     * Saves a ban snapshot for the given player.
     */
    public void saveSnapshot(Player player, PlayerData data, String check, String bannedBy, String duration) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("player", player.getName());
        snapshot.put("uuid", player.getUniqueId().toString());
        snapshot.put("timestamp", new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ").format(new Date()));
        snapshot.put("banned_by", bannedBy);
        snapshot.put("check", check);
        snapshot.put("duration", duration);

        // Copy violations map
        Map<String, Integer> violations = new LinkedHashMap<>(data.violations);
        snapshot.put("violations", violations);

        int totalVL = data.getTotalViolations();
        snapshot.put("total_vl", totalVL);

        int confidence = calculateConfidence(check, totalVL);
        snapshot.put("confidence", confidence);

        String json = gson.toJson(snapshot);
        plugin.getDatabaseManager().saveHistory(player.getName(), json);
        
        // Also save to file as backup
        File file = new File(historyDir, player.getName().toLowerCase() + ".json");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(file), StandardCharsets.UTF_8)) {
            writer.write(json);
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to save ban history backup for " + player.getName() + ": " + e.getMessage());
        }
    }

    /**
     * Reads and returns the JSON string for a player's ban history.
     * Returns null if no history found.
     */
    public String getHistory(String playerName) {
        // Try DB first
        String dbHistory = plugin.getDatabaseManager().getHistory(playerName);
        if (dbHistory != null) {
            return dbHistory;
        }
        
        // Fallback to local file
        File file = new File(historyDir, playerName.toLowerCase() + ".json");
        if (!file.exists()) {
            return null;
        }
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append("\n");
            }
            return sb.toString().trim();
        } catch (IOException e) {
            plugin.getLogger().warning("Failed to read ban history fallback for " + playerName + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Calculates a guilt confidence percentage (0-100) based on check reliability and VL.
     * Highly reliable checks (triggerbot, autoclicker) = 99%
     * VL > 100 = 95%, VL > 50 = 85%, VL > 30 = 70%, else 50%
     */
    private int calculateConfidence(String check, int totalVL) {
        String c = check.toLowerCase();
        if (c.contains("triggerbot") || c.contains("autoclicker")) {
            return 99;
        }
        if (totalVL > 100) return 95;
        if (totalVL > 50) return 85;
        if (totalVL > 30) return 70;
        return 50;
    }
}
