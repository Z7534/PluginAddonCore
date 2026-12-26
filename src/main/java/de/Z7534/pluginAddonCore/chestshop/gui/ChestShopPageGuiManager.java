package de.Z7534.pluginAddonCore.chestshop.gui;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopPageService;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopBufferSynchronizer;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopSignUpdater;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Verwaltet geoeffnete Multi-Page ChestShop-Lager-GUIs mit exklusivem Sitzungs-Lock pro Shop,
 * vereinheitlichtem Slot-Mapping ueber Einzel- und Doppelkisten, Seitenwechsel-Navigation,
 * Entnahme-Modus fuer ueberzaehlige Seiten nach Rang-Downgrades sowie atomarem Zurueckschreiben
 * und Puffer-Sync beim Schliessen.
 */
public final class ChestShopPageGuiManager {

    public static final int GUI_SIZE = 54;
    public static final int STORAGE_SLOTS = ChestShopStorageConfig.SLOTS_PER_PAGE; // 45
    public static final int SLOT_PREVIOUS_PAGE = 45;
    public static final int SLOT_INFO = 49;
    public static final int SLOT_NEXT_PAGE = 53;

    private final PluginAddonCore plugin;
    private final ChestShopStorageConfig config;
    private final ChestShopPageService pageService;
    private final ChestShopStorageManager storageManager;
    private final ChestShopBufferSynchronizer synchronizer;

    private final Map<String, ActiveGuiSession> activeBySignKey = new HashMap<>();
    private final Map<UUID, ActiveGuiSession> activeByViewer = new HashMap<>();

    public ChestShopPageGuiManager(
            PluginAddonCore plugin,
            ChestShopStorageConfig config,
            ChestShopPageService pageService,
            ChestShopStorageManager storageManager,
            ChestShopBufferSynchronizer synchronizer
    ) {
        this.plugin = plugin;
        this.config = config;
        this.pageService = pageService;
        this.storageManager = storageManager;
        this.synchronizer = synchronizer;
    }

    public boolean isShopOpen(@Nullable String signKey) {
        return signKey != null && activeBySignKey.containsKey(signKey);
    }

    public @Nullable ActiveGuiSession getSessionBySignKey(@Nullable String signKey) {
        return signKey != null ? activeBySignKey.get(signKey) : null;
    }

    public @Nullable ActiveGuiSession getSessionByViewer(@Nullable UUID viewerUuid) {
        return viewerUuid != null ? activeByViewer.get(viewerUuid) : null;
    }

    /**
     * Oeffnet das Multi-Page-Lager-GUI fuer einen ChestShop auf Seite 1.
     *
     * @return {@code true}, wenn das Multi-Page-GUI geoeffnet (oder ein Lock-Hinweis gesendet) wurde;
     *         {@code false}, wenn der normale Vanilla-Container geoeffnet werden soll
     */
    public boolean openShopGui(Player viewer, ChestShopRecord record, Inventory physicalInventory) {
        if (record.migrateAndReconcile(physicalInventory)) {
            storageManager.markDirty();
        }
        int physicalSize = physicalInventory.getSize();
        int allowedPages = pageService.resolveAllowedPagesForShop(record);
        int highestOccupiedPage = record.getHighestOccupiedPage(physicalSize);
        int viewablePages = Math.max(allowedPages, highestOccupiedPage);

        if (viewablePages <= 1 && !config.isOpenGuiForSinglePage()) {
            return false;
        }

        // Exklusiver Lock: Nur ein Spieler gleichzeitig darf dasselbe Shop-Lager bearbeiten
        ActiveGuiSession existing = activeBySignKey.get(record.getSignKey());
        if (existing != null && !existing.viewerUuid.equals(viewer.getUniqueId())) {
            Player other = Bukkit.getPlayer(existing.viewerUuid);
            if (other != null && other.isOnline()) {
                viewer.sendMessage(config.formatShopInUse(other.getName()));
                viewer.playSound(viewer.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return true;
            }
            // Verwaiste Session sauber schliessen
            closeAndFinalizeSession(existing, false);
        }

        // Falls der Spieler noch eine andere Session offen hatte, sauber abschliessen
        ActiveGuiSession previousForPlayer = activeByViewer.get(viewer.getUniqueId());
        if (previousForPlayer != null) {
            closeAndFinalizeSession(previousForPlayer, false);
        }

        ActiveGuiSession session = new ActiveGuiSession(
                record,
                viewer.getUniqueId(),
                physicalSize,
                allowedPages,
                viewablePages,
                1
        );

        activeBySignKey.put(record.getSignKey(), session);
        activeByViewer.put(viewer.getUniqueId(), session);

        openPageInventory(viewer, session, physicalInventory, 1);
        return true;
    }

    /**
     * Wechselt innerhalb einer aktiven Sitzung nahtlos auf eine andere Seite.
     */
    public void switchPage(Player viewer, ActiveGuiSession session, int targetPage) {
        if (targetPage < 1 || targetPage > session.viewablePages || targetPage == session.currentPage) {
            return;
        }

        Inventory physicalInv = storageManager.resolvePhysicalInventory(session.record);
        if (physicalInv == null) {
            closeAndFinalizeSession(session, true);
            return;
        }

        // Aktuelle Seite zuerst verlustfrei in Backing-Storage schreiben
        flushCurrentPageToBacking(session, physicalInv);

        // Erlaubte / sichtbare Seiten neu bewerten (falls eine ueberzaehlige Seite gerade geleert wurde)
        session.physicalSize = physicalInv.getSize();
        session.allowedPages = pageService.resolveAllowedPagesForShop(session.record);
        int highestOccupied = session.record.getHighestOccupiedPage(session.physicalSize);
        session.viewablePages = Math.max(session.allowedPages, highestOccupied);

        int clampedTarget = Math.max(1, Math.min(targetPage, session.viewablePages));
        session.currentPage = clampedTarget;
        session.switchingPage = true;
        try {
            openPageInventory(viewer, session, physicalInv, clampedTarget);
            viewer.playSound(viewer.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
        } finally {
            session.switchingPage = false;
        }
    }

    /**
     * Schreibt die aktuell angezeigten 45 Storage-Slots aus dem GUI-Inventar sofort
     * in den physischen Container ({@code u < physicalSize}) bzw. in {@code extraSlots}
     * ({@code u >= physicalSize}) zurueck und aktualisiert das Info-Item.
     */
    public void flushCurrentPageToBacking(ActiveGuiSession session, @Nullable Inventory physicalInv) {
        Inventory guiInv = session.currentInventory;
        if (guiInv == null) {
            return;
        }
        if (physicalInv == null) {
            physicalInv = storageManager.resolvePhysicalInventory(session.record);
        }
        if (physicalInv != null && session.record.migrateAndReconcile(physicalInv)) {
            storageManager.markDirty();
        }

        int physicalSize = physicalInv != null ? physicalInv.getSize() : session.physicalSize;
        session.physicalSize = physicalSize;
        int pageStart = (session.currentPage - 1) * STORAGE_SLOTS;

        for (int guiSlot = 0; guiSlot < STORAGE_SLOTS; guiSlot++) {
            ItemStack item = guiInv.getItem(guiSlot);
            ItemStack normalized = (item == null || item.getType().isAir() || item.getAmount() <= 0) ? null : item.clone();
            int unifiedSlot = pageStart + guiSlot;

            if (unifiedSlot < physicalSize) {
                if (physicalInv != null) {
                    physicalInv.setItem(unifiedSlot, normalized);
                }
            } else {
                session.record.setExtraSlot(unifiedSlot, normalized);
            }
        }

        session.record.cleanupEmptyExtraSlots();
        storageManager.markDirty();

        // Info-Item in der Navigationsleiste live aktualisieren
        if (physicalInv != null) {
            guiInv.setItem(SLOT_INFO, createInfoItem(session, physicalInv));
            ChestShopSignUpdater.updateSign(session.record, physicalInv);
        }
    }

    /**
     * Wird von {@code InventoryCloseEvent} aufgerufen. Ignoriert den Zwischen-Close beim Seitenwechsel.
     */
    public void handleInventoryClose(ActiveGuiSession session, Inventory closedInventory) {
        if (session.switchingPage || session.currentInventory != closedInventory) {
            return;
        }
        closeAndFinalizeSession(session, false);
    }

    /**
     * Erzwingt das Schliessen einer aktiven Shop-Sitzung (z. B. beim Shop-Abbau oder Plugin-Disable).
     */
    public void forceCloseShop(String signKey) {
        ActiveGuiSession session = activeBySignKey.get(signKey);
        if (session != null) {
            closeAndFinalizeSession(session, true);
        }
    }

    public void closeAllSessions() {
        List<ActiveGuiSession> snapshot = new ArrayList<>(activeBySignKey.values());
        for (ActiveGuiSession session : snapshot) {
            closeAndFinalizeSession(session, true);
        }
    }

    public void closeAndFinalizeSession(ActiveGuiSession session, boolean closePlayerView) {
        if (session.closed) {
            return;
        }
        session.closed = true;

        activeBySignKey.remove(session.record.getSignKey(), session);
        activeByViewer.remove(session.viewerUuid, session);

        Inventory physicalInv = storageManager.resolvePhysicalInventory(session.record);
        flushCurrentPageToBacking(session, physicalInv);

        if (physicalInv != null) {
            synchronizer.rebalance(session.record, physicalInv);
            ChestShopSignUpdater.updateSign(session.record, physicalInv);
        }
        storageManager.saveIfDirty();

        if (closePlayerView) {
            Player viewer = Bukkit.getPlayer(session.viewerUuid);
            if (viewer != null && viewer.isOnline()
                    && viewer.getOpenInventory().getTopInventory() == session.currentInventory) {
                viewer.closeInventory();
            }
        }
    }

    private void openPageInventory(Player viewer, ActiveGuiSession session, Inventory physicalInv, int page) {
        Component title = config.formatGuiTitle(page, session.viewablePages);
        ChestShopPageHolder holder = new ChestShopPageHolder(session);
        Inventory guiInv = Bukkit.createInventory(holder, GUI_SIZE, title);
        holder.setInventory(guiInv);

        int physicalSize = physicalInv.getSize();
        session.physicalSize = physicalSize;
        int pageStart = (page - 1) * STORAGE_SLOTS;

        // 45 Storage-Slots aus physischem Container + extraSlots laden
        for (int guiSlot = 0; guiSlot < STORAGE_SLOTS; guiSlot++) {
            int unifiedSlot = pageStart + guiSlot;
            ItemStack item;
            if (unifiedSlot < physicalSize) {
                item = physicalInv.getItem(unifiedSlot);
            } else {
                item = session.record.getExtraSlot(unifiedSlot);
            }
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                guiInv.setItem(guiSlot, item.clone());
            }
        }

        // Untere Navigationsleiste (Slots 45..53)
        boolean lockedPage = session.isCurrentPageLocked();
        ItemStack filler = createFillerItem(lockedPage ? config.getLockedFillerMaterial() : config.getFillerMaterial());
        for (int slot = STORAGE_SLOTS; slot < GUI_SIZE; slot++) {
            guiInv.setItem(slot, filler);
        }

        if (page > 1) {
            guiInv.setItem(SLOT_PREVIOUS_PAGE, createNavArrow(config.formatPreviousPageName(page - 1)));
        }
        if (page < session.viewablePages) {
            guiInv.setItem(SLOT_NEXT_PAGE, createNavArrow(config.formatNextPageName(page + 1)));
        }
        guiInv.setItem(SLOT_INFO, createInfoItem(session, physicalInv));

        session.currentInventory = guiInv;
        viewer.openInventory(guiInv);
        if (viewer.getOpenInventory().getTopInventory() != guiInv) {
            session.closed = true;
            activeBySignKey.remove(session.record.getSignKey(), session);
            activeByViewer.remove(viewer.getUniqueId(), session);
        }
    }

    private ItemStack createFillerItem(Material material) {
        ItemStack pane = new ItemStack(material);
        ItemMeta meta = pane.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.empty());
            pane.setItemMeta(meta);
        }
        return pane;
    }

    private ItemStack createNavArrow(Component name) {
        ItemStack arrow = new ItemStack(Material.ARROW);
        ItemMeta meta = arrow.getItemMeta();
        if (meta != null) {
            meta.displayName(name);
            arrow.setItemMeta(meta);
        }
        return arrow;
    }

    private ItemStack createInfoItem(ActiveGuiSession session, Inventory physicalInv) {
        int totalItems = 0;
        int usedSlots = 0;

        for (int i = 0; i < physicalInv.getSize(); i++) {
            ItemStack stack = physicalInv.getItem(i);
            if (stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                totalItems += stack.getAmount();
                usedSlots++;
            }
        }
        for (ItemStack stack : session.record.getExtraSlots().values()) {
            if (stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                totalItems += stack.getAmount();
                usedSlots++;
            }
        }

        int totalSlots = session.allowedPages * STORAGE_SLOTS;
        boolean lockedPage = session.isCurrentPageLocked();

        ItemStack icon = new ItemStack(lockedPage ? Material.BARRIER : Material.CHEST);
        ItemMeta meta = icon.getItemMeta();
        if (meta != null) {
            meta.displayName(config.formatInfoName());
            meta.lore(config.formatInfoLore(
                    session.currentPage,
                    session.viewablePages,
                    session.allowedPages,
                    totalItems,
                    usedSlots,
                    totalSlots,
                    session.record.getMode(),
                    lockedPage
            ));
            icon.setItemMeta(meta);
        }
        return icon;
    }

    public PluginAddonCore getPlugin() {
        return plugin;
    }

    public static final class ActiveGuiSession {
        private final ChestShopRecord record;
        private final UUID viewerUuid;
        private int physicalSize;
        private int allowedPages;
        private int viewablePages;
        private int currentPage;
        private @Nullable Inventory currentInventory;
        private boolean switchingPage;
        private boolean closed;

        ActiveGuiSession(
                ChestShopRecord record,
                UUID viewerUuid,
                int physicalSize,
                int allowedPages,
                int viewablePages,
                int currentPage
        ) {
            this.record = record;
            this.viewerUuid = viewerUuid;
            this.physicalSize = physicalSize;
            this.allowedPages = allowedPages;
            this.viewablePages = viewablePages;
            this.currentPage = currentPage;
        }

        public ChestShopRecord getRecord() {
            return record;
        }

        public UUID getViewerUuid() {
            return viewerUuid;
        }

        public int getAllowedPages() {
            return allowedPages;
        }

        public int getViewablePages() {
            return viewablePages;
        }

        public int getCurrentPage() {
            return currentPage;
        }

        public boolean isCurrentPageLocked() {
            return currentPage > allowedPages;
        }

        public boolean isClosed() {
            return closed;
        }
    }
}
