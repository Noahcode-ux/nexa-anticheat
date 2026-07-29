package dev.noahcode.nexaac.manager;

import dev.noahcode.nexaac.NexaAC;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public class UpdateManager implements Listener {

    private final NexaAC plugin;
    private final String currentVersion;
    private boolean updateAvailable = false;
    private String latestVersion = "";

    public UpdateManager(NexaAC plugin) {
        this.plugin = plugin;
        this.currentVersion = plugin.getDescription().getVersion();
        plugin.getServer().getPluginManager().registerEvents(this, plugin);
    }

    public void checkForUpdates() {
        String urlVal = plugin.getConfig().getString("updates.manifest-url", "");
        if (urlVal.isEmpty() || urlVal.contains("YOUR_GIST_URL")) {
            urlVal = "https://gist.githubusercontent.com/Noahcode-ux/13b0f26687a0d60a947b53d07036c9e6/raw/58767fda782d7b199a84d4fbb67f2357bf7fbcbd/nexaac-manifest.json";
        }
        final String manifestUrlStr = urlVal;

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            try {
                URL url = new URL(manifestUrlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(5000);
                conn.setReadTimeout(5000);

                if (conn.getResponseCode() == 200) {
                    try (InputStreamReader reader = new InputStreamReader(conn.getInputStream())) {
                        JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                        if (json.has("version") && json.has("download-url")) {
                            latestVersion = json.get("version").getAsString();
                            String downloadUrl = json.get("download-url").getAsString();

                            if (isNewer(currentVersion, latestVersion)) {
                                updateAvailable = true;
                                plugin.getLogger().warning("=================================================");
                                plugin.getLogger().warning("  [NexaAC Update] A NEW VERSION IS AVAILABLE!");
                                plugin.getLogger().warning("  Current: v" + currentVersion + " | Latest: v" + latestVersion);
                                plugin.getLogger().warning("  Staging update download asynchronously...");
                                plugin.getLogger().warning("=================================================");

                                stageDownload(downloadUrl);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to check for updates: " + e.getMessage());
            }
        });
    }

    private void stageDownload(String downloadUrlStr) {
        try {
            File updateFolder = new File(plugin.getDataFolder(), "update");
            if (!updateFolder.exists()) {
                updateFolder.mkdirs();
            }

            File targetFile = new File(updateFolder, "NexaAC.jar");
            URL url = new URL(downloadUrlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);

            try (InputStream in = conn.getInputStream()) {
                Files.copy(in, targetFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }

            plugin.getLogger().info("=================================================");
            plugin.getLogger().info("  [NexaAC Update] Update staged successfully!");
            plugin.getLogger().info("  File saved to: plugins/NexaAC/update/NexaAC.jar");
            plugin.getLogger().info("  The update will be applied on the next restart.");
            plugin.getLogger().info("=================================================");
        } catch (Exception e) {
            plugin.getLogger().warning("Failed to download staged update: " + e.getMessage());
        }
    }

    private boolean isNewer(String current, String latest) {
        try {
            String[] currParts = current.split("\\.");
            String[] lateParts = latest.split("\\.");
            int length = Math.max(currParts.length, lateParts.length);
            for (int i = 0; i < length; i++) {
                int currVer = i < currParts.length ? Integer.parseInt(currParts[i].replaceAll("[^0-9]", "")) : 0;
                int lateVer = i < lateParts.length ? Integer.parseInt(lateParts[i].replaceAll("[^0-9]", "")) : 0;
                if (currVer < lateVer) return true;
                if (currVer > lateVer) return false;
            }
        } catch (Exception e) {
            // fallback to string inequality if parsing fails
            return !current.equals(latest);
        }
        return false;
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.hasPermission("nexaac.update") && updateAvailable) {
            player.sendMessage(ChatColor.translateAlternateColorCodes('&', 
                "&8[&d&lNexaAC&8] &a&lUpdate Available! &7A newer version (&e" + latestVersion + "&7) has been detected and staged for installation. Re-run or restart to apply."));
        }
    }
}
