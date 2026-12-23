package de.Z7534.pluginAddonCore.chestshop.listener;

import com.phoenixplugins.phoenixshop.api.events.PlayerShopCreateEvent;
import com.phoenixplugins.phoenixshop.api.events.PlayerShopPreTradeEvent;
import com.phoenixplugins.phoenixshop.api.events.PlayerShopRemoveEvent;
import com.phoenixplugins.phoenixshop.api.events.PlayerShopTradeEvent;
import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.gui.ChestShopPageGuiManager;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopNotificationManager;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopPageService;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopBufferSynchronizer;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopSignUpdater;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.Inventory;

import java.util.UUID;

/**
 * PhoenixShop-API-Listener fuer alle ChestShop-Lebenszyklus- und Handels-Events:
 * <ul>
 *     <li>{@link PlayerShopCreateEvent}: Registriert neue ChestShops inklusive aktuellem Seiten-Limit.</li>
 *     <li>{@link PlayerShopPreTradeEvent}: Verhindert Race-Conditions/Dupes waehrend das Multi-Page-GUI offen ist.</li>
 *     <li>{@link PlayerShopTradeEvent}: Aktualisiert Metadaten und triggert Auto-Refill / Auto-Overflow.</li>
 *     <li>{@link PlayerShopRemoveEvent}: Schliesst offene GUIs und droppt Items aus Zusatzseiten sicher.</li>
 * </ul>
 */
public final class PhoenixShopChestShopListener implements Listener {

    private final PluginAddonCore plugin;
    private final ChestShopStorageConfig config;
    private final ChestShopPageService pageService;
    private final ChestShopStorageManager storageManager;
    private final ChestShopBufferSynchronizer synchronizer;
    private final ChestShopPageGuiManager guiManager;
    private final ChestShopNotificationManager notificationManager;

    public PhoenixShopChestShopListener(
            PluginAddonCore plugin,
            ChestShopStorageConfig config,
            ChestShopPageService pageService,
            ChestShopStorageManager storageManager,
            ChestShopBufferSynchronizer synchronizer,
            ChestShopPageGuiManager guiManager,
            ChestShopNotificationManager notificationManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.pageService = pageService;
        this.storageManager = storageManager;
        this.synchronizer = synchronizer;
        this.guiManager = guiManager;
        this.notificationManager = notificationManager;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerShopCreate(PlayerShopCreateEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        Location signLoc = event.getLocation();
        UUID ownerUuid = event.getOwner();
        Player onlineOwner = ownerUuid != null ? Bukkit.getPlayer(ownerUuid) : null;
        int resolvedPages = onlineOwner != null
                ? pageService.resolveAllowedPages(onlineOwner)
                : config.getDefaultPages();

        ChestShopRecord record = storageManager.getOrCreateBySignLocation(
                signLoc,
                ownerUuid,
                event.getOwnerName(),
                event.getItem(),
                event.getMode(),
                null,
                false,
                resolvedPages
        );
        if (record != null) {
            storageManager.saveIfDirty();
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlayerShopPreTrade(PlayerShopPreTradeEvent event) {
        if (!config.isEnabled() || event.isAdmin()) {
            return;
        }

        Location signLoc = event.getLocation();
        if (signLoc == null || signLoc.getWorld() == null) {
            return;
        }

        String signKey = ChestShopStorageManager.toLocationKey(signLoc);
        if (guiManager.isShopOpen(signKey)) {
            event.setCancelled(true);
            Player customer = event.getPlayer();
            if (customer != null && customer.isOnline()) {
                customer.sendMessage(config.formatShopBeingRestocked());
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerShopTrade(PlayerShopTradeEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        Location signLoc = event.getLocation();
        if (signLoc == null || signLoc.getWorld() == null) {
            return;
        }

        UUID ownerUuid = event.getOwner();
        Player onlineOwner = ownerUuid != null ? Bukkit.getPlayer(ownerUuid) : null;
        int resolvedPages = onlineOwner != null ? pageService.resolveAllowedPages(onlineOwner) : -1;

        ChestShopRecord record = storageManager.getOrCreateBySignLocation(
                signLoc,
                ownerUuid,
                event.getOwnerName(),
                event.getItem(),
                event.getMode(),
                event.paysInItems() ? event.getPaymentItem() : null,
                event.isAdmin(),
                resolvedPages
        );
        if (record == null || record.isAdminShop()) {
            return;
        }

        if (notificationManager != null) {
            notificationManager.recordTrade(event);
        }

        final var tradeKind = event.getKind();

        // 1 Tick nach dem Trade synchronisieren, sobald PhoenixShop alle Items bewegt hat
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (guiManager.isShopOpen(record.getSignKey())) {
                return;
            }
            Inventory physicalInv = storageManager.resolvePhysicalInventory(record);
            if (physicalInv != null) {
                if (synchronizer.rebalance(record, physicalInv)) {
                    storageManager.markDirty();
                }
                ChestShopSignUpdater.updateSign(record, physicalInv);
                if (notificationManager != null) {
                    int totalStock = ChestShopSignUpdater.countTotalAvailableItems(record, physicalInv);
                    notificationManager.checkLowStock(record, totalStock, tradeKind);
                    notificationManager.saveIfDirty();
                }
            } else if (notificationManager != null) {
                notificationManager.saveIfDirty();
            }
            storageManager.saveIfDirty();
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerShopRemove(PlayerShopRemoveEvent event) {
        Location signLoc = event.getLocation();
        if (signLoc == null || signLoc.getWorld() == null) {
            return;
        }

        ChestShopRecord record = storageManager.getBySignLocation(signLoc);
        if (record == null) {
            return;
        }

        guiManager.forceCloseShop(record.getSignKey());
        if (notificationManager != null) {
            notificationManager.clearShopState(record.getSignKey());
        }
        int dropped = storageManager.dropExtraItems(record, null);
        storageManager.removeRecord(record);
        storageManager.saveIfDirty();

        if (dropped > 0 && event.getOwner() != null) {
            Player owner = Bukkit.getPlayer(event.getOwner());
            if (owner != null && owner.isOnline()) {
                owner.sendMessage(config.formatExtraItemsDropped(dropped));
            }
        }
    }
}
