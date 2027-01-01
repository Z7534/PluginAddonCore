package de.Z7534.pluginAddonCore;

import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.config.PhoenixShopPrefixProvider;
import de.Z7534.pluginAddonCore.chestshop.gui.ChestShopPageGuiManager;
import de.Z7534.pluginAddonCore.chestshop.listener.ChestShopInventoryListener;
import de.Z7534.pluginAddonCore.chestshop.listener.PhoenixShopChestShopListener;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopNotificationManager;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopPageService;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopBufferSynchronizer;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import de.Z7534.pluginAddonCore.command.PluginAddonCoreCommand;
import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.config.StackLimitConfig;
import de.Z7534.pluginAddonCore.spawner.coreprotect.SpawnerCoreProtectBridge;
import de.Z7534.pluginAddonCore.spawner.coreprotect.SpawnerCoreProtectConfig;
import de.Z7534.pluginAddonCore.spawner.coreprotect.SpawnerCoreProtectListener;
import de.Z7534.pluginAddonCore.spawner.gui.SellPriceGuiPacketHook;
import de.Z7534.pluginAddonCore.spawner.gui.SellPriceGuiTrackingListener;
import de.Z7534.pluginAddonCore.spawner.listener.SpawnerSellMultiplierListener;
import de.Z7534.pluginAddonCore.spawner.listener.SpawnerStackLimitListener;
import de.Z7534.pluginAddonCore.spawner.service.GlobalSellBoostManager;
import de.Z7534.pluginAddonCore.spawner.service.SellMultiplierService;
import de.Z7534.pluginAddonCore.spawner.service.StackLimitService;
import de.Z7534.pluginAddonCore.util.ConfigUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;

/**
 * Hauptklasse von PluginAddonCore:
 * <ul>
 *     <li>SmartSpawner-Modul: Per-Player &amp; Permission Stack-Limit sowie Sell-Multiplier inkl. Live-GUI-Preisanzeige (ProtocolLib)</li>
 *     <li>PhoenixShop-Modul: Permission-basierte Multi-Page ChestShop-Lager mit automatischem Kisten-Sync</li>
 * </ul>
 */
public final class PluginAddonCore extends JavaPlugin {

    // --- SmartSpawner-Modul ---
    private StackLimitConfig stackLimitConfig;
    private StackLimitService stackLimitService;
    private SellMultiplierConfig sellMultiplierConfig;
    private SellMultiplierService sellMultiplierService;
    private GlobalSellBoostManager globalSellBoostManager;
    private SpawnerCoreProtectConfig spawnerCoreProtectConfig;
    private SpawnerCoreProtectBridge spawnerCoreProtectBridge;

    private SpawnerStackLimitListener stackLimitListener;
    private SpawnerSellMultiplierListener sellMultiplierListener;
    private SellPriceGuiTrackingListener sellPriceGuiTrackingListener;
    private SellPriceGuiPacketHook sellPriceGuiPacketHook;
    private SpawnerCoreProtectListener spawnerCoreProtectListener;

    // --- PhoenixShop ChestShop-Modul ---
    private PhoenixShopPrefixProvider phoenixShopPrefixProvider;
    private ChestShopStorageConfig chestShopConfig;
    private ChestShopPageService chestShopPageService;
    private ChestShopStorageManager chestShopStorageManager;
    private ChestShopBufferSynchronizer chestShopSynchronizer;
    private ChestShopPageGuiManager chestShopGuiManager;
    private ChestShopNotificationManager chestShopNotificationManager;

    private PhoenixShopChestShopListener phoenixShopChestShopListener;
    private ChestShopInventoryListener chestShopInventoryListener;

    @Override
    public void onEnable() {
        ConfigUtil.loadAndSync(this, new File(getDataFolder(), "config.yml"), "config.yml");
        reloadConfig();

        // 1. SmartSpawner-Modul initialisieren
        this.stackLimitConfig = new StackLimitConfig(this);
        this.stackLimitService = new StackLimitService(this.stackLimitConfig);
        this.sellMultiplierConfig = new SellMultiplierConfig(this);
        this.sellMultiplierService = new SellMultiplierService(this.sellMultiplierConfig);
        this.globalSellBoostManager = new GlobalSellBoostManager(this, this.sellMultiplierConfig);
        this.sellMultiplierService.setGlobalBoostManager(this.globalSellBoostManager);
        this.spawnerCoreProtectConfig = new SpawnerCoreProtectConfig(this);

        PluginManager pm = Bukkit.getPluginManager();
        if (pm.isPluginEnabled("SmartSpawner") || isSmartSpawnerPresent()) {
            this.stackLimitListener = new SpawnerStackLimitListener(this.stackLimitConfig, this.stackLimitService);
            pm.registerEvents(this.stackLimitListener, this);

            this.sellMultiplierListener = new SpawnerSellMultiplierListener(this.sellMultiplierConfig, this.sellMultiplierService);
            pm.registerEvents(this.sellMultiplierListener, this);

            getLogger().info("SmartSpawner Stack-Limit-Modul aktiviert (Standard-Limit: "
                    + stackLimitConfig.getDefaultLimit() + ").");
            getLogger().info("SmartSpawner Sell-Multiplier-Modul aktiviert (Basis: x"
                    + SellMultiplierConfig.formatCleanNumber(sellMultiplierConfig.getBaseMultiplier())
                    + ", Standard: x"
                    + SellMultiplierConfig.formatCleanNumber(sellMultiplierConfig.getDefaultMultiplier()) + ").");

            if (pm.isPluginEnabled("ProtocolLib")) {
                this.sellPriceGuiTrackingListener = new SellPriceGuiTrackingListener(
                        this.sellMultiplierConfig,
                        this.sellMultiplierService
                );
                pm.registerEvents(this.sellPriceGuiTrackingListener, this);
                this.sellPriceGuiPacketHook = new SellPriceGuiPacketHook(
                        this,
                        this.sellMultiplierConfig,
                        this.sellMultiplierService,
                        this.sellPriceGuiTrackingListener
                );
                getLogger().info("ProtocolLib Live-GUI-Verkaufswert-Anzeige aktiviert (Waehrung: "
                        + sellMultiplierConfig.getCurrencySymbol() + ").");
            } else {
                getLogger().warning("ProtocolLib wurde nicht gefunden! Die Live-GUI-Verkaufswert-Anzeige ist inaktiv (der Sell-Multiplier beim Verkaufen funktioniert trotzdem).");
            }

            if (pm.isPluginEnabled("CoreProtect") || isCoreProtectPresent()) {
                this.spawnerCoreProtectBridge = new SpawnerCoreProtectBridge(getLogger());
                if (this.spawnerCoreProtectBridge.isAvailable()) {
                    this.spawnerCoreProtectBridge.setSpawnerContainerInspectEnabled(
                            this.spawnerCoreProtectConfig.isEnabled()
                                    && this.spawnerCoreProtectConfig.isEnableInspectorRightClick()
                    );
                    this.spawnerCoreProtectListener = new SpawnerCoreProtectListener(
                            this,
                            this.spawnerCoreProtectConfig,
                            this.spawnerCoreProtectBridge
                    );
                    pm.registerEvents(this.spawnerCoreProtectListener, this);
                    getLogger().info("SmartSpawner CoreProtect-Logging aktiviert (CoreProtect API v"
                            + this.spawnerCoreProtectBridge.getApiVersion() + ").");
                } else {
                    getLogger().warning("CoreProtect wurde gefunden, aber die CoreProtect-API ist deaktiviert (api-enabled: false).");
                }
            } else {
                getLogger().info("CoreProtect wurde nicht gefunden – das SmartSpawner CoreProtect-Logging ist inaktiv.");
            }
        } else {
            getLogger().warning("SmartSpawner wurde nicht gefunden! Die Spawner-Module sind inaktiv.");
        }

        // 2. PhoenixShop Multi-Page ChestShop-Modul initialisieren
        this.phoenixShopPrefixProvider = new PhoenixShopPrefixProvider(this);
        this.chestShopConfig = new ChestShopStorageConfig(this, this.phoenixShopPrefixProvider);
        this.chestShopPageService = new ChestShopPageService(this.chestShopConfig);
        this.chestShopStorageManager = new ChestShopStorageManager(this);
        this.chestShopSynchronizer = new ChestShopBufferSynchronizer(this.chestShopConfig, this.chestShopPageService);
        this.chestShopGuiManager = new ChestShopPageGuiManager(
                this,
                this.chestShopConfig,
                this.chestShopPageService,
                this.chestShopStorageManager,
                this.chestShopSynchronizer
        );
        this.chestShopNotificationManager = new ChestShopNotificationManager(this, this.chestShopConfig);

        if (pm.isPluginEnabled("PhoenixShop") || isPhoenixShopPresent()) {
            this.chestShopStorageManager.load();
            this.chestShopNotificationManager.load();
            pm.registerEvents(this.chestShopNotificationManager, this);

            this.phoenixShopChestShopListener = new PhoenixShopChestShopListener(
                    this,
                    this.chestShopConfig,
                    this.chestShopPageService,
                    this.chestShopStorageManager,
                    this.chestShopSynchronizer,
                    this.chestShopGuiManager,
                    this.chestShopNotificationManager
            );
            pm.registerEvents(this.phoenixShopChestShopListener, this);

            this.chestShopInventoryListener = new ChestShopInventoryListener(
                    this,
                    this.chestShopConfig,
                    this.chestShopStorageManager,
                    this.chestShopSynchronizer,
                    this.chestShopGuiManager
            );
            pm.registerEvents(this.chestShopInventoryListener, this);

            getLogger().info("PhoenixShop Multi-Page ChestShop-Modul aktiviert (Standard-Seiten: "
                    + chestShopConfig.getDefaultPages() + ", Max-Seiten: " + chestShopConfig.getMaxPages() + ").");
        } else {
            getLogger().warning("PhoenixShop wurde nicht gefunden! Das Multi-Page ChestShop-Modul ist inaktiv.");
        }

        // 3. Zentraler Modul-Befehl (/pluginaddoncore)
        PluginCommand cmd = getCommand("pluginaddoncore");
        if (cmd != null) {
            PluginAddonCoreCommand executor = new PluginAddonCoreCommand(
                    this,
                    this.stackLimitConfig,
                    this.sellMultiplierConfig,
                    this.sellMultiplierService,
                    this.globalSellBoostManager,
                    this.spawnerCoreProtectConfig,
                    this.spawnerCoreProtectBridge,
                    this.chestShopConfig,
                    this.chestShopPageService,
                    this.chestShopStorageManager
            );
            cmd.setExecutor(executor);
            cmd.setTabCompleter(executor);
        }

        new de.Z7534.pluginAddonCore.util.GitHubUpdateChecker(this, "Z7534", "PluginAddonCore", "pluginaddoncore.admin").start();
    }

    @Override
    public void onDisable() {
        // PhoenixShop ChestShop-Modul zuerst sauber abschliessen und speichern
        if (this.chestShopGuiManager != null) {
            this.chestShopGuiManager.closeAllSessions();
        }
        if (this.chestShopStorageManager != null) {
            this.chestShopStorageManager.flushSyncOnShutdown();
        }
        if (this.chestShopNotificationManager != null) {
            this.chestShopNotificationManager.saveIfDirty();
            HandlerList.unregisterAll(this.chestShopNotificationManager);
            this.chestShopNotificationManager = null;
        }
        if (this.globalSellBoostManager != null) {
            this.globalSellBoostManager.shutdown();
            this.globalSellBoostManager = null;
        }
        if (this.chestShopInventoryListener != null) {
            HandlerList.unregisterAll(this.chestShopInventoryListener);
            this.chestShopInventoryListener = null;
        }
        if (this.phoenixShopChestShopListener != null) {
            HandlerList.unregisterAll(this.phoenixShopChestShopListener);
            this.phoenixShopChestShopListener = null;
        }

        // SmartSpawner-Modul sauber deregistrieren
        if (this.spawnerCoreProtectListener != null) {
            HandlerList.unregisterAll(this.spawnerCoreProtectListener);
            this.spawnerCoreProtectListener.clearState();
            this.spawnerCoreProtectListener = null;
        }
        if (this.spawnerCoreProtectBridge != null) {
            this.spawnerCoreProtectBridge.shutdown();
            this.spawnerCoreProtectBridge = null;
        }
        if (this.sellPriceGuiPacketHook != null) {
            this.sellPriceGuiPacketHook.unregister();
            this.sellPriceGuiPacketHook = null;
        }
        if (this.sellPriceGuiTrackingListener != null) {
            HandlerList.unregisterAll(this.sellPriceGuiTrackingListener);
            this.sellPriceGuiTrackingListener.clearAll();
            this.sellPriceGuiTrackingListener = null;
        }
        if (this.sellMultiplierListener != null) {
            HandlerList.unregisterAll(this.sellMultiplierListener);
            this.sellMultiplierListener = null;
        }
        if (this.stackLimitListener != null) {
            HandlerList.unregisterAll(this.stackLimitListener);
            this.stackLimitListener.clearCooldowns();
            this.stackLimitListener = null;
        }
    }

    public void reloadSpawnerModule() {
        ConfigUtil.loadAndSync(this, new File(getDataFolder(), "config.yml"), "config.yml");
        reloadConfig();
        if (this.stackLimitConfig != null) {
            this.stackLimitConfig.load();
        }
        if (this.sellMultiplierConfig != null) {
            this.sellMultiplierConfig.load();
        }
        if (this.spawnerCoreProtectConfig != null) {
            this.spawnerCoreProtectConfig.load();
        }
        if (this.spawnerCoreProtectBridge != null && this.spawnerCoreProtectConfig != null) {
            this.spawnerCoreProtectBridge.setSpawnerContainerInspectEnabled(
                    this.spawnerCoreProtectConfig.isEnabled()
                            && this.spawnerCoreProtectConfig.isEnableInspectorRightClick()
            );
        }
        if (this.spawnerCoreProtectListener != null) {
            this.spawnerCoreProtectListener.clearState();
        }
        if (this.stackLimitListener != null) {
            this.stackLimitListener.clearCooldowns();
        }
        if (this.sellPriceGuiTrackingListener != null) {
            this.sellPriceGuiTrackingListener.refreshActiveSessionsOnReload();
        }
    }

    public void reloadChestShopModule() {
        ConfigUtil.loadAndSync(this, new File(getDataFolder(), "config.yml"), "config.yml");
        reloadConfig();
        if (this.phoenixShopPrefixProvider != null) {
            this.phoenixShopPrefixProvider.invalidate();
        }
        if (this.chestShopConfig != null) {
            this.chestShopConfig.load();
        }
    }

    public void reloadAllModules() {
        reloadSpawnerModule();
        reloadChestShopModule();
    }

    private boolean isSmartSpawnerPresent() {
        try {
            Class.forName("github.nighter.smartspawner.api.events.SpawnerStackEvent");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private boolean isPhoenixShopPresent() {
        try {
            Class.forName("com.phoenixplugins.phoenixshop.api.events.PlayerShopTradeEvent");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private boolean isCoreProtectPresent() {
        try {
            Class.forName("net.coreprotect.CoreProtect");
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    public SpawnerCoreProtectConfig getSpawnerCoreProtectConfig() {
        return spawnerCoreProtectConfig;
    }

    public SpawnerCoreProtectBridge getSpawnerCoreProtectBridge() {
        return spawnerCoreProtectBridge;
    }

    public StackLimitConfig getStackLimitConfig() {
        return stackLimitConfig;
    }

    public StackLimitService getStackLimitService() {
        return stackLimitService;
    }

    public SellMultiplierConfig getSellMultiplierConfig() {
        return sellMultiplierConfig;
    }

    public SellMultiplierService getSellMultiplierService() {
        return sellMultiplierService;
    }

    public GlobalSellBoostManager getGlobalSellBoostManager() {
        return globalSellBoostManager;
    }

    public SellPriceGuiTrackingListener getSellPriceGuiTrackingListener() {
        return sellPriceGuiTrackingListener;
    }

    public ChestShopStorageConfig getChestShopConfig() {
        return chestShopConfig;
    }

    public ChestShopPageService getChestShopPageService() {
        return chestShopPageService;
    }

    public ChestShopStorageManager getChestShopStorageManager() {
        return chestShopStorageManager;
    }
}
