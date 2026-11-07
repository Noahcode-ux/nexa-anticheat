package dev.noahcode.nexaac.config;

import dev.noahcode.nexaac.NexaAC;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

public class ConfigMigrator {

    private final NexaAC plugin;

    public ConfigMigrator(NexaAC plugin) {
        this.plugin = plugin;
    }

    public void migrateAndReload() {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            plugin.getLogger().warning("[NexaAC] Could not create plugin data folder. Using in-memory defaults.");
            plugin.reloadConfig();
            return;
        }

        File configFile = new File(dataFolder, "config.yml");
        if (!configFile.exists()) {
            plugin.saveDefaultConfig();
            plugin.reloadConfig();
            return;
        }

        YamlConfiguration defaults = loadDefaultConfig();
        if (defaults == null) {
            plugin.getLogger().severe("[NexaAC] Failed to load bundled config.yml defaults.");
            plugin.reloadConfig();
            return;
        }

        YamlConfiguration ownerConfig = new YamlConfiguration();
        ownerConfig.options().parseComments(true);

        try {
            ownerConfig.load(configFile);
        } catch (InvalidConfigurationException e) {
            plugin.getLogger().severe("[NexaAC] config.yml is invalid YAML. Keeping file unchanged and using bundled defaults in memory.");
            applyDefaultsInMemory(defaults);
            return;
        } catch (IOException e) {
            plugin.getLogger().severe("[NexaAC] Failed to read config.yml: " + e.getMessage());
            plugin.reloadConfig();
            return;
        }

        if (!isMigrationRequired(defaults, ownerConfig)) {
            plugin.reloadConfig();
            return;
        }

        warnRemovedKeys(ownerConfig, defaults);

        List<String> addedKeys = addMissingKeys(ownerConfig, defaults);
        if (addedKeys.isEmpty()) {
            plugin.reloadConfig();
            return;
        }

        if (!createBackup(configFile, ownerConfig.get("config-version"))) {
            plugin.reloadConfig();
            return;
        }

        try {
            ownerConfig.options().parseComments(true);
            ownerConfig.save(configFile);
            for (String key : addedKeys) {
                plugin.getLogger().info("[NexaAC] Config updated: added " + key);
            }
        } catch (IOException e) {
            plugin.getLogger().severe("[NexaAC] Failed to save migrated config.yml: " + e.getMessage());
        }

        plugin.reloadConfig();
    }

    private YamlConfiguration loadDefaultConfig() {
        try (InputStream inputStream = plugin.getResource("config.yml")) {
            if (inputStream == null) {
                return null;
            }
            YamlConfiguration defaults = new YamlConfiguration();
            defaults.options().parseComments(true);
            defaults.load(new InputStreamReader(inputStream, StandardCharsets.UTF_8));
            return defaults;
        } catch (IOException | InvalidConfigurationException e) {
            plugin.getLogger().severe("[NexaAC] Failed to parse bundled config.yml: " + e.getMessage());
            return null;
        }
    }

    private boolean isMigrationRequired(YamlConfiguration defaults, YamlConfiguration ownerConfig) {
        Object defaultVersion = defaults.get("config-version");
        Object savedVersion = ownerConfig.get("config-version");
        return compareVersions(defaultVersion, savedVersion) > 0;
    }

    private int compareVersions(Object defaultVersion, Object savedVersion) {
        if (defaultVersion == null) {
            return 0;
        }
        if (savedVersion == null) {
            return 1;
        }

        String[] leftParts = defaultVersion.toString().split("\\.");
        String[] rightParts = savedVersion.toString().split("\\.");
        int max = Math.max(leftParts.length, rightParts.length);

        for (int i = 0; i < max; i++) {
            int left = parseVersionPart(leftParts, i);
            int right = parseVersionPart(rightParts, i);
            if (left != right) {
                return Integer.compare(left, right);
            }
        }
        return 0;
    }

    private int parseVersionPart(String[] parts, int index) {
        if (index >= parts.length) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[index].replaceAll("[^0-9]", ""));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private List<String> addMissingKeys(YamlConfiguration ownerConfig, YamlConfiguration defaults) {
        List<String> addedKeys = new ArrayList<>();
        for (String key : defaults.getKeys(true)) {
            if (defaults.isConfigurationSection(key)) {
                continue;
            }
            if (!ownerConfig.isSet(key)) {
                ownerConfig.set(key, defaults.get(key));
                addedKeys.add(key);
            }
        }
        return addedKeys;
    }

    private void warnRemovedKeys(YamlConfiguration ownerConfig, YamlConfiguration defaults) {
        for (String key : ownerConfig.getKeys(true)) {
            if (ownerConfig.isConfigurationSection(key)) {
                continue;
            }
            if (!defaults.isSet(key)) {
                plugin.getLogger().warning("[NexaAC] Config key is no longer used but was kept: " + key);
            }
        }
    }

    private boolean createBackup(File configFile, Object previousVersion) {
        File backupFile = buildBackupFile(configFile, previousVersion);
        try {
            Files.copy(configFile.toPath(), backupFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            plugin.getLogger().severe("[NexaAC] Failed to create config backup at " + backupFile.getName() + ": " + e.getMessage());
            return false;
        }
    }

    private File buildBackupFile(File configFile, Object previousVersion) {
        String baseName;
        if (previousVersion != null && !previousVersion.toString().trim().isEmpty()) {
            String safeVersion = previousVersion.toString().replaceAll("[^A-Za-z0-9._-]", "_");
            baseName = "config-" + safeVersion + ".yml.bak";
        } else {
            baseName = "config.yml.bak";
        }

        File backup = new File(configFile.getParentFile(), baseName);
        if (!backup.exists()) {
            return backup;
        }

        int suffix = 1;
        while (true) {
            File candidate = new File(configFile.getParentFile(), baseName + "." + suffix);
            if (!candidate.exists()) {
                return candidate;
            }
            suffix++;
        }
    }

    private void applyDefaultsInMemory(YamlConfiguration defaults) {
        FileConfiguration currentConfig = plugin.getConfig();
        currentConfig.setDefaults(defaults);
        currentConfig.options().copyDefaults(true);
    }
}
