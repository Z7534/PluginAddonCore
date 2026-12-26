package de.Z7534.pluginAddonCore.chestshop.listener;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.gui.ChestShopPageGuiManager;
import de.Z7534.pluginAddonCore.chestshop.gui.ChestShopPageHolder;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopBufferSynchronizer;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopSignUpdater;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.Container;
import org.bukkit.block.Sign;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Steuert das Oeffnen des Multi-Page ChestShop-Lager-GUIs beim Rechtsklick auf autorisierte
 * Shop-Container, schuetzt die Navigationsleiste sowie gesperrte Seiten (Withdraw-Only),
 * synchronisiert Trichter-Einlagerungen und sichert Extra-Items beim Block-Abbau.
 */
public final class ChestShopInventoryListener implements Listener {

    private final PluginAddonCore plugin;
    private final ChestShopStorageConfig config;
    private final ChestShopStorageManager storageManager;
    private final ChestShopBufferSynchronizer synchronizer;
    private final ChestShopPageGuiManager guiManager;

    public ChestShopInventoryListener(
            PluginAddonCore plugin,
            ChestShopStorageConfig config,
            ChestShopStorageManager storageManager,
            ChestShopBufferSynchronizer synchronizer,
            ChestShopPageGuiManager guiManager
    ) {
        this.plugin = plugin;
        this.config = config;
        this.storageManager = storageManager;
        this.synchronizer = synchronizer;
        this.guiManager = guiManager;
    }

    /**
     * Laeuft auf {@link EventPriority#HIGH} mit {@code ignoreCancelled = true}:
     * PhoenixShop blockiert unberechtigte Spieler bereits vorher, sodass automatisch nur
     * Besitzer, PhoenixShop-Staff und Admins das Multi-Page-GUI oeffnen koennen.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onContainerRightClick(PlayerInteractEvent event) {
        if (!config.isEnabled()) {
            return;
        }
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getHand() != EquipmentSlot.HAND) {
            return;
        }

        Block clicked = event.getClickedBlock();
        if (clicked == null || !ChestShopStorageManager.isSupportedContainer(clicked)) {
            return;
        }

        Player player = event.getPlayer();
        // Beim Ducken mit Item in der Hand normales Platzieren (z. B. Trichter/Schild) erlauben
        if (player.isSneaking() && !player.getInventory().getItemInMainHand().getType().isAir()) {
            return;
        }

        ChestShopRecord record = storageManager.findByContainerBlock(clicked);
        if (record == null) {
            // Vorhandene PhoenixShop-ChestShops (vor PluginAddonCore erstellt) automatisch ueber PDC erkennen
            record = storageManager.detectAndRegisterExistingShop(clicked, player.getUniqueId(), player.getName());
        }
        if (record == null || record.isAdminShop()) {
            return;
        }

        if (!(clicked.getState() instanceof Container container)) {
            return;
        }

        Inventory physicalInv = container.getInventory();
        if (guiManager.openShopGui(player, record, physicalInv)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof ChestShopPageHolder holder)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }

        ChestShopPageGuiManager.ActiveGuiSession session = holder.getSession();
        int rawSlot = event.getRawSlot();
        int topSize = topInv.getSize(); // 54

        // 1. Klick in die Navigationsleiste (Slots 45..53)
        if (rawSlot >= ChestShopPageGuiManager.STORAGE_SLOTS && rawSlot < topSize) {
            event.setCancelled(true);
            if (rawSlot == ChestShopPageGuiManager.SLOT_PREVIOUS_PAGE && session.getCurrentPage() > 1) {
                guiManager.switchPage(player, session, session.getCurrentPage() - 1);
            } else if (rawSlot == ChestShopPageGuiManager.SLOT_NEXT_PAGE
                    && session.getCurrentPage() < session.getViewablePages()) {
                guiManager.switchPage(player, session, session.getCurrentPage() + 1);
            }
            return;
        }

        // 2. Gesperrte Seite (nach Rang-Downgrade): Nur Entnahme erlaubt, kein Einlagern!
        if (session.isCurrentPageLocked()) {
            if (isDepositIntoTopInventory(event, topSize)) {
                event.setCancelled(true);
                player.sendMessage(config.formatPageLockedWithdrawOnly(session.getAllowedPages()));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
        }

        // 3. Nach dem Klick im naechsten Tick live in physische Kiste + extraSlots flushen
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!session.isClosed()) {
                guiManager.flushCurrentPageToBacking(session, null);
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (!(topInv.getHolder() instanceof ChestShopPageHolder holder)) {
            return;
        }
        if (!(event.getWhoClicked() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }

        ChestShopPageGuiManager.ActiveGuiSession session = holder.getSession();
        int topSize = topInv.getSize();

        for (int rawSlot : event.getRawSlots()) {
            if (rawSlot >= ChestShopPageGuiManager.STORAGE_SLOTS && rawSlot < topSize) {
                event.setCancelled(true);
                return;
            }
            if (session.isCurrentPageLocked() && rawSlot >= 0 && rawSlot < ChestShopPageGuiManager.STORAGE_SLOTS) {
                event.setCancelled(true);
                player.sendMessage(config.formatPageLockedWithdrawOnly(session.getAllowedPages()));
                player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.7f, 1.0f);
                return;
            }
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!session.isClosed()) {
                guiManager.flushCurrentPageToBacking(session, null);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent event) {
        Inventory topInv = event.getView().getTopInventory();
        if (topInv.getHolder() instanceof ChestShopPageHolder holder) {
            guiManager.handleInventoryClose(holder.getSession(), topInv);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperMove(InventoryMoveItemEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        ChestShopRecord sourceRecord = storageManager.findByInventory(event.getSource());
        if (sourceRecord != null && guiManager.isShopOpen(sourceRecord.getSignKey())) {
            event.setCancelled(true);
            return;
        }

        ChestShopRecord destRecord = storageManager.findByInventory(event.getDestination());
        if (destRecord != null) {
            if (guiManager.isShopOpen(destRecord.getSignKey())) {
                event.setCancelled(true);
                return;
            }
            // Wenn ein Trichter Items in den Shop einfuegt, naechsten Tick automatisch auf Extra-Seiten balancieren
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (guiManager.isShopOpen(destRecord.getSignKey())) {
                    return;
                }
                Inventory phys = storageManager.resolvePhysicalInventory(destRecord);
                if (phys != null && synchronizer.rebalance(destRecord, phys)) {
                    storageManager.markDirty();
                    storageManager.saveIfDirty();
                }
            });
        }
    }

    /**
     * Sicherheitsnetz falls ein Shop-Container (inkl. beider Haelften einer Doppelkiste)
     * oder das Shop-Schild ohne vorheriges {@code PlayerShopRemoveEvent} abgebaut wird.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Block broken = event.getBlock();
        ChestShopRecord record = storageManager.findByContainerBlock(broken);
        if (record == null) {
            record = storageManager.getBySignLocation(broken.getLocation());
        }
        if (record == null) {
            return;
        }

        final String signKey = record.getSignKey();
        final Location dropLoc = broken.getLocation();
        final Player breaker = event.getPlayer();

        Bukkit.getScheduler().runTask(plugin, () -> verifyShopIntegrityAfterDestruction(signKey, dropLoc, breaker));
    }

    /**
     * Explosions-Schutz (TNT, Creeper, Wither etc.): Droppt Extra-Items sicher und entfernt
     * den Shop-Eintrag, wenn eine Shop-Kiste oder deren Schild gesprengt wird.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        handleExplodedBlocks(event.blockList());
    }

    /**
     * Block-Explosions-Schutz (Bett im Nether/End, Respawn-Anchor etc.).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        handleExplodedBlocks(event.blockList());
    }

    private void handleExplodedBlocks(List<Block> explodedBlocks) {
        if (explodedBlocks.isEmpty()) {
            return;
        }

        Map<String, Location> affectedShops = new LinkedHashMap<>();
        for (Block block : explodedBlocks) {
            ChestShopRecord byContainer = storageManager.findByContainerBlock(block);
            if (byContainer != null) {
                affectedShops.putIfAbsent(byContainer.getSignKey(), block.getLocation());
            }
            ChestShopRecord bySign = storageManager.getBySignLocation(block.getLocation());
            if (bySign != null) {
                affectedShops.putIfAbsent(bySign.getSignKey(), block.getLocation());
            }
        }

        if (affectedShops.isEmpty()) {
            return;
        }

        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Map.Entry<String, Location> entry : affectedShops.entrySet()) {
                verifyShopIntegrityAfterDestruction(entry.getKey(), entry.getValue(), null);
            }
        });
    }

    /**
     * Prueft 1 Tick nach Block-Abbau oder Explosion, ob Schild und Container noch intakt sind.
     * Erkennt beide Haelften einer Doppelkiste: ueberlebt die primaere Haelfte samt Schild,
     * wird nur ein ggf. offenes GUI geschlossen und das Schild aktualisiert; andernfalls
     * werden Extra-Items gedroppt und der Shop-Datensatz sauber entfernt.
     */
    private void verifyShopIntegrityAfterDestruction(String signKey, Location fallbackDropLoc, @Nullable Player notifyPlayer) {
        ChestShopRecord stillPresent = storageManager.getBySignKey(signKey);
        if (stillPresent == null) {
            return;
        }

        Location signLoc = ChestShopStorageManager.fromLocationKey(stillPresent.getSignKey());
        boolean signIntact = signLoc != null
                && signLoc.getWorld() != null
                && signLoc.getBlock().getState() instanceof Sign;

        Block resolvedContainer = signIntact ? ChestShopStorageManager.resolveContainerBlockFromSign(signLoc) : null;
        if (signIntact && resolvedContainer != null && ChestShopStorageManager.isSupportedContainer(resolvedContainer)) {
            // Shop ueberlebt (z. B. sekundaere Haelfte einer Doppelkiste wurde entfernt)
            String survivingKey = ChestShopStorageManager.toLocationKey(resolvedContainer.getLocation());
            if (!survivingKey.equals(stillPresent.getContainerKey())) {
                storageManager.updateContainerKey(stillPresent, survivingKey);
            }
            guiManager.forceCloseShop(stillPresent.getSignKey());
            Inventory phys = storageManager.resolvePhysicalInventory(stillPresent);
            if (phys != null) {
                ChestShopSignUpdater.updateSign(stillPresent, phys);
            }
            return;
        }

        // Schild oder primaerer Container zerstoert -> Extra-Items sichern und Datensatz entfernen
        guiManager.forceCloseShop(stillPresent.getSignKey());
        int dropped = storageManager.dropExtraItems(stillPresent, fallbackDropLoc);
        storageManager.removeRecord(stillPresent);
        storageManager.saveIfDirty();
        if (dropped > 0 && notifyPlayer != null && notifyPlayer.isOnline()) {
            notifyPlayer.sendMessage(config.formatExtraItemsDropped(dropped));
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        ChestShopPageGuiManager.ActiveGuiSession session = guiManager.getSessionByViewer(event.getPlayer().getUniqueId());
        if (session != null) {
            guiManager.closeAndFinalizeSession(session, false);
        }
    }

    private static boolean isDepositIntoTopInventory(InventoryClickEvent event, int topSize) {
        int rawSlot = event.getRawSlot();
        InventoryAction action = event.getAction();

        // Shift-Klick aus dem Spieler-Inventar in das obere Lager-Inventar
        if (rawSlot >= topSize && action == InventoryAction.MOVE_TO_OTHER_INVENTORY) {
            return true;
        }

        // Doppelklick sammelt Items zusammen -> koennte Slots im oberen Inventar veraendern
        if (action == InventoryAction.COLLECT_TO_CURSOR) {
            return false; // Nimmt nur Items auf den Cursor (Entnahme)
        }

        // Direktklick im oberen Bereich (Slots 0..44)
        if (rawSlot >= 0 && rawSlot < ChestShopPageGuiManager.STORAGE_SLOTS) {
            return switch (action) {
                case PLACE_ALL, PLACE_ONE, PLACE_SOME, SWAP_WITH_CURSOR -> true;
                case HOTBAR_SWAP, HOTBAR_MOVE_AND_READD -> {
                    int hotbarBtn = event.getHotbarButton();
                    if (hotbarBtn >= 0) {
                        ItemStack hotbarItem = event.getWhoClicked().getInventory().getItem(hotbarBtn);
                        yield hotbarItem != null && !hotbarItem.getType().isAir();
                    }
                    // Offhand-Swap (F-Taste)
                    ItemStack offhand = event.getWhoClicked().getInventory().getItemInOffHand();
                    yield !offhand.getType().isAir();
                }
                default -> false;
            };
        }

        return false;
    }
}
