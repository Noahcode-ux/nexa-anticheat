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
import java.net.URI;
import java.net.URL;
import java.security.MessageDigest;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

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
        String manifestUrlStr = plugin.getConfig().getString("updates.manifest-url", "");
        if (manifestUrlStr == null || manifestUrlStr.isBlank() || manifestUrlStr.contains("YOUR_GIST_URL")) {
            plugin.getLogger().info("[NexaAC Update] updates.manifest-url is empty; skipping update checks.");
            return;
        }
        if (!isHttpsUrl(manifestUrlStr)) {
            plugin.getLogger().warning("[NexaAC Update] Manifest URL must use HTTPS.");
            return;
        }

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
                        if (json.has("version") && json.has("download-url") && json.has("sha256")) {
                            latestVersion = json.get("version").getAsString();
                            String downloadUrl = json.get("download-url").getAsString();
                            String expectedSha256 = json.get("sha256").getAsString();

                            if (isNewer(currentVersion, latestVersion)) {
                                updateAvailable = true;
                                plugin.getLogger().warning("=================================================");
                                plugin.getLogger().warning("  [NexaAC Update] A NEW VERSION IS AVAILABLE!");
                                plugin.getLogger().warning("  Current: v" + currentVersion + " | Latest: v" + latestVersion);
                                if (!plugin.getConfig().getBoolean("updates.auto-download", false)) {
                                    plugin.getLogger().warning("  Auto-download disabled (updates.auto-download=false).");
                                    plugin.getLogger().warning("  Enable it to stage updates automatically.");
                                    plugin.getLogger().warning("=================================================");
                                    return;
                                }
                                plugin.getLogger().warning("  Staging update download asynchronously...");
                                plugin.getLogger().warning("=================================================");

                                stageDownload(downloadUrl, expectedSha256);
                            }
                        }
                    }
                }
            } catch (Exception e) {
                plugin.getLogger().warning("Failed to check for updates: " + e.getMessage());
            }
        });
    }

    private void stageDownload(String downloadUrlStr, String expectedSha256) {
        try {
            if (!isHttpsUrl(downloadUrlStr)) {
                plugin.getLogger().warning("Rejected updater download URL because it is not HTTPS.");
                return;
            }
            File updateFolder = Bukkit.getUpdateFolderFile();
            if (!updateFolder.exists()) {
                updateFolder.mkdirs();
            }

            File targetFile = new File(updateFolder, "NexaAC.jar");
            URL url = new URL(downloadUrlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            final long maxSize = 20L * 1024L * 1024L;
            try (InputStream in = conn.getInputStream()) {
                copyWithLimit(in, targetFile.toPath(), maxSize);
            }

            String actualSha256 = sha256Hex(targetFile);
            if (!actualSha256.equalsIgnoreCase(expectedSha256.trim())) {
                Files.deleteIfExists(targetFile.toPath());
                plugin.getLogger().warning("Update download hash mismatch. File deleted.");
                return;
            }

            plugin.getLogger().info("=================================================");
            plugin.getLogger().info("  [NexaAC Update] Update staged successfully!");
            plugin.getLogger().info("  File saved to: " + targetFile.getPath());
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

            private boolean isHttpsUrl(String url) {
                try {
                    return "https".equalsIgnoreCase(URI.create(url).getScheme());
                } catch (Exception e) {
                    return false;
                }
            }

            private void copyWithLimit(InputStream input, java.nio.file.Path target, long maxBytes) throws Exception {
                java.nio.file.Path temp = Files.createTempFile("nexaac-update", ".jar");
                long total = 0L;
                try (java.io.OutputStream out = Files.newOutputStream(temp, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > maxBytes) {
                            throw new IllegalStateException("Update file exceeds maximum allowed size.");
                        }
                        out.write(buffer, 0, read);
                    }
                } catch (Exception e) {
                    Files.deleteIfExists(temp);
                    throw e;
                }
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }

            private String sha256Hex(File file) throws Exception {
                MessageDigest digest = MessageDigest.getInstance("SHA-256");
                try (InputStream in = Files.newInputStream(file.toPath())) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        digest.update(buffer, 0, read);
                    }
                }
                StringBuilder sb = new StringBuilder();
                for (byte b : digest.digest()) {
                    sb.append(String.format(Locale.ROOT, "%02x", b));
                }
                return sb.toString();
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
