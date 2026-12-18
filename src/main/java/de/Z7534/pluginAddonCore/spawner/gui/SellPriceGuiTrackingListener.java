package de.Z7534.pluginAddonCore.spawner.gui;

import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.service.SellMultiplierService;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Verfolgt geoeffnete SmartSpawner-GUIs pro Spieler, damit der ProtocolLib-Packet-Filter
 * thread-sicher den live berechneten Verkaufswert (inkl. Multiplikator &amp; Waehrung) rendern kann.
 */
public final class SellPriceGuiTrackingListener implements Listener {

    private static final double EPSILON = 1e-9;

    private final SellMultiplierConfig config;
    private final SellMultiplierService multiplierService;

    private final Map<UUID, ActivePriceGuiSession> activeSessions = new ConcurrentHashMap<>();

    public SellPriceGuiTrackingListener(
            SellMultiplierConfig config,
            SellMultiplierService multiplierService
    ) {
        this.config = config;
        this.multiplierService = multiplierService;
    }

    public @Nullable ActivePriceGuiSession getSession(@Nullable UUID playerUuid) {
        if (playerUuid == null || !config.isGuiPriceDisplayEnabled()) {
            return null;
        }
        return activeSessions.get(playerUuid);
    }

    public void clearAll() {
        activeSessions.clear();
    }

    /**
     * Aktualisiert nach einem {@code /pac reload} alle offenen GUI-Sitzungen sofort.
     */
    public void refreshActiveSessionsOnReload() {
        if (!config.isGuiPriceDisplayEnabled()) {
            activeSessions.clear();
            return;
        }

        for (Map.Entry<UUID, ActivePriceGuiSession> entry : activeSessions.entrySet()) {
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || !player.isOnline()) {
                activeSessions.remove(entry.getKey(), entry.getValue());
                continue;
            }
            double updatedMultiplier = multiplierService.resolveEffectiveMultiplier(player);
            entry.getValue().setMultiplier(updatedMultiplier);
            player.updateInventory();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!config.isGuiPriceDisplayEnabled()) {
            return;
        }
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }

        UUID uuid = player.getUniqueId();
        Inventory topInventory = event.getInventory();
        InventoryHolder holder = topInventory.getHolder();

        if (!SmartSpawnerPriceBridge.isSmartSpawnerPriceGui(holder)) {
            activeSessions.remove(uuid);
            return;
        }

        double multiplier = multiplierService.resolveEffectiveMultiplier(player);
        boolean hasMultiplier = Math.abs(multiplier - 1.0) >= EPSILON;
        if (!hasMultiplier && !config.isReplaceCurrencyWithoutMultiplier()) {
            activeSessions.remove(uuid);
            return;
        }

        Object spawnerData = SmartSpawnerPriceBridge.extractSpawnerData(holder);
        ActivePriceGuiSession session = new ActivePriceGuiSession(
                topInventory,
                spawnerData,
                topInventory.getSize(),
                multiplier
        );
        activeSessions.put(uuid, session);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Inventory closedInventory = event.getInventory();
        activeSessions.computeIfPresent(uuid, (id, session) ->
                session.getTrackedInventory() == closedInventory ? null : session);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        activeSessions.remove(event.getPlayer().getUniqueId());
    }
}
