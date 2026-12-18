package de.Z7534.pluginAddonCore.util;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.logging.Level;

public final class ConfigUtil {

    private ConfigUtil() {}

    public static YamlConfiguration loadAndSync(Plugin plugin, File file, String resourcePath) {
        if (resourcePath != null && resourcePath.startsWith("/")) {
            resourcePath = resourcePath.substring(1);
        }

        if (!file.exists()) {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            try {
                plugin.saveResource(resourcePath, false);
            } catch (Exception e) {
                plugin.getLogger().warning("Konnte Standardressource '" + resourcePath + "' nicht initial anlegen: " + e.getMessage());
            }
            YamlConfiguration cfg = YamlConfiguration.loadConfiguration(file);
            setFallbackDefaults(plugin, cfg, resourcePath);
            return cfg;
        }

        YamlConfiguration diskConfig = YamlConfiguration.loadConfiguration(file);

        try (InputStream stream = plugin.getResource(resourcePath)) {
            if (stream == null) {
                return diskConfig;
            }

            YamlConfiguration defaultConfig = YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8));

            boolean changed = false;

            try {
                List<String> defaultHeader = defaultConfig.options().getHeader();
                List<String> currentHeader = diskConfig.options().getHeader();
                if ((currentHeader == null || currentHeader.isEmpty()) && defaultHeader != null && !defaultHeader.isEmpty()) {
                    diskConfig.options().setHeader(defaultHeader);
                    changed = true;
                }
            } catch (Throwable ignored) {
            }

            for (String key : defaultConfig.getKeys(true)) {
                if (!diskConfig.contains(key, true)) {
                    if (defaultConfig.isConfigurationSection(key)) {
                        if (!diskConfig.isConfigurationSection(key)) {
                            diskConfig.createSection(key);
                            changed = true;
                        }
                    } else {
                        diskConfig.set(key, defaultConfig.get(key));
                        changed = true;
                    }

                    try {
                        List<String> comments = defaultConfig.getComments(key);
                        if (comments != null && !comments.isEmpty()) {
                            diskConfig.setComments(key, comments);
                        }
                        List<String> inlineComments = defaultConfig.getInlineComments(key);
                        if (inlineComments != null && !inlineComments.isEmpty()) {
                            diskConfig.setInlineComments(key, inlineComments);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }

            diskConfig.setDefaults(defaultConfig);

            if (changed) {
                diskConfig.save(file);
                String displayPath;
                try {
                    displayPath = plugin.getDataFolder().toPath().relativize(file.toPath()).toString().replace('\\', '/');
                } catch (Exception ignored) {
                    displayPath = file.getName();
                }
                plugin.getLogger().info("Config aktualisiert: Fehlende Optionen in '" + displayPath + "' wurden automatisch ergänzt.");
            }
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Fehler beim Abgleich von " + file.getName() + " mit den Standardwerten", e);
        }

        return diskConfig;
    }

    private static void setFallbackDefaults(Plugin plugin, YamlConfiguration config, String resourcePath) {
        try (InputStream stream = plugin.getResource(resourcePath)) {
            if (stream != null) {
                config.setDefaults(YamlConfiguration.loadConfiguration(
                        new InputStreamReader(stream, StandardCharsets.UTF_8)));
            }
        } catch (Exception ignored) {
        }
    }
}
