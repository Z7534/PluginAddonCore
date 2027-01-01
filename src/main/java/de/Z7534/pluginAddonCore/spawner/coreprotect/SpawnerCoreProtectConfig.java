package de.Z7534.pluginAddonCore.spawner.coreprotect;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Konfiguration fuer das SmartSpawner CoreProtect-Logging-Modul
 * ({@code spawner-coreprotect} in {@code config.yml}).
 */
public final class SpawnerCoreProtectConfig {

    private final JavaPlugin plugin;

    private boolean enabled = true;
    private boolean enableInspectorRightClick = true;
    private boolean logPlaceAndStack = true;
    private boolean logBreakAndRemove = true;
    private boolean logExplosions = true;
    private boolean logStorageClicks = true;
    private boolean logTakeAll = true;
    private boolean logDropAll = true;
    private boolean logSellAll = true;
    private boolean logBreakLostItems = true;
    private boolean logInteractions = true;

    public SpawnerCoreProtectConfig(JavaPlugin plugin) {
        this.plugin = plugin;
        load();
    }

    /**
     * Erzeugt eine direkte In-Memory-Konfiguration (z. B. fuer Unit-Tests).
     */
    SpawnerCoreProtectConfig(
            boolean enabled,
            boolean enableInspectorRightClick,
            boolean logPlaceAndStack,
            boolean logBreakAndRemove,
            boolean logExplosions,
            boolean logStorageClicks,
            boolean logTakeAll,
            boolean logDropAll,
            boolean logSellAll,
            boolean logBreakLostItems,
            boolean logInteractions
    ) {
        this.plugin = null;
        this.enabled = enabled;
        this.enableInspectorRightClick = enableInspectorRightClick;
        this.logPlaceAndStack = logPlaceAndStack;
        this.logBreakAndRemove = logBreakAndRemove;
        this.logExplosions = logExplosions;
        this.logStorageClicks = logStorageClicks;
        this.logTakeAll = logTakeAll;
        this.logDropAll = logDropAll;
        this.logSellAll = logSellAll;
        this.logBreakLostItems = logBreakLostItems;
        this.logInteractions = logInteractions;
    }

    public void load() {
        if (plugin == null) {
            return;
        }
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("spawner-coreprotect");
        if (section == null) {
            return;
        }
        this.enabled = section.getBoolean("enabled", true);
        this.enableInspectorRightClick = section.getBoolean("enable-inspector-right-click", true);
        this.logPlaceAndStack = section.getBoolean("log-place-and-stack", true);
        this.logBreakAndRemove = section.getBoolean("log-break-and-remove", true);
        this.logExplosions = section.getBoolean("log-explosions", true);
        this.logStorageClicks = section.getBoolean("log-storage-clicks", true);
        this.logTakeAll = section.getBoolean("log-take-all", true);
        this.logDropAll = section.getBoolean("log-drop-all", true);
        this.logSellAll = section.getBoolean("log-sell-all", true);
        this.logBreakLostItems = section.getBoolean("log-break-lost-items", true);
        this.logInteractions = section.getBoolean("log-interactions", true);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isEnableInspectorRightClick() {
        return enableInspectorRightClick;
    }

    public boolean isLogPlaceAndStack() {
        return logPlaceAndStack;
    }

    public boolean isLogBreakAndRemove() {
        return logBreakAndRemove;
    }

    public boolean isLogExplosions() {
        return logExplosions;
    }

    public boolean isLogStorageClicks() {
        return logStorageClicks;
    }

    public boolean isLogTakeAll() {
        return logTakeAll;
    }

    public boolean isLogDropAll() {
        return logDropAll;
    }

    public boolean isLogSellAll() {
        return logSellAll;
    }

    public boolean isLogBreakLostItems() {
        return logBreakLostItems;
    }

    public boolean isLogInteractions() {
        return logInteractions;
    }
}
