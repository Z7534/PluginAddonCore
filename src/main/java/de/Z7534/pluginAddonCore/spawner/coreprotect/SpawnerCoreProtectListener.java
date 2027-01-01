package de.Z7534.pluginAddonCore.spawner.coreprotect;

import github.nighter.smartspawner.api.data.SpawnerDataDTO;
import github.nighter.smartspawner.api.events.SpawnerDropAllEvent;
import github.nighter.smartspawner.api.events.SpawnerEggChangeEvent;
import github.nighter.smartspawner.api.events.SpawnerExpClaimEvent;
import github.nighter.smartspawner.api.events.SpawnerExplodeEvent;
import github.nighter.smartspawner.api.events.SpawnerOpenGUIEvent;
import github.nighter.smartspawner.api.events.SpawnerPlaceEvent;
import github.nighter.smartspawner.api.events.SpawnerPlayerBreakEvent;
import github.nighter.smartspawner.api.events.SpawnerRemoveEvent;
import github.nighter.smartspawner.api.events.SpawnerSellEvent;
import github.nighter.smartspawner.api.events.SpawnerStackEvent;
import github.nighter.smartspawner.api.events.SpawnerTakeAllEvent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Vollstaendiger CoreProtect-Logging-Listener fuer SmartSpawner:
 * <ul>
 *     <li><b>Block- &amp; Stack-Logs:</b> Abbauen (einzeln &amp; Sneak-Stack), Entfernen per GUI,
 *         Stapeln (Hand &amp; GUI), Sneak-Platzieren (exakte Stueckzahl) und Explosionen.</li>
 *     <li><b>Item-Entnahmen (Container-Log {@code co_container}):</b> Einzel-/Halb-/Stack-Klicks
 *         im Storage-GUI (exakte tatsaechlich verschobene Menge), Take-All (exakte tatsaechlich
 *         aufgenommene Menge), Drop-Page, Sell-All sowie verlorene Items beim Komplett-Abbau.</li>
 *     <li><b>Inspektor-Schutz ({@code /co i}):</b> Verhindert, dass SmartSpawner beim Inspizieren
 *         mit {@code /co inspect} das Spawner-GUI oeffnet, Spawner stackt, Eier aendert oder abbaut.</li>
 * </ul>
 */
public final class SpawnerCoreProtectListener implements Listener {

    private static final int STORAGE_ITEM_SLOTS = 45;
    private static final long INTERACTION_DEBOUNCE_MS = 1000L;
    private static final long PENDING_PLACE_TTL_MS = 1500L;
    private static final long RECENT_SELL_TTL_MS = 5000L;

    private final JavaPlugin plugin;
    private final SpawnerCoreProtectConfig config;
    private final SpawnerCoreProtectBridge bridge;

    private final Map<UUID, StorageSession> storageSessions = new ConcurrentHashMap<>();
    private final Map<UUID, PendingPlace> pendingPlaces = new ConcurrentHashMap<>();
    private final Map<String, Long> recentSellTimestamps = new ConcurrentHashMap<>();
    private final Map<String, Long> lastInteractionTimestamps = new ConcurrentHashMap<>();

    public SpawnerCoreProtectListener(
            JavaPlugin plugin,
            SpawnerCoreProtectConfig config,
            SpawnerCoreProtectBridge bridge
    ) {
        this.plugin = plugin;
        this.config = config;
        this.bridge = bridge;
    }

    public void clearState() {
        storageSessions.clear();
        pendingPlaces.clear();
        recentSellTimestamps.clear();
        lastInteractionTimestamps.clear();
    }

    // =========================================================================
    // 1. CoreProtect Inspector-Guard (/co i darf kein SmartSpawner-GUI oeffnen)
    // =========================================================================

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInspectGuardOpenGui(SpawnerOpenGUIEvent event) {
        if (shouldBlockForInspect(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInspectGuardInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player
                && SmartSpawnerReflectionBridge.isAnySmartSpawnerGui(event.getInventory().getHolder(false))
                && shouldBlockForInspect(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInspectGuardStack(SpawnerStackEvent event) {
        if (shouldBlockForInspect(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInspectGuardEggChange(SpawnerEggChangeEvent event) {
        if (shouldBlockForInspect(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInspectGuardBreak(SpawnerPlayerBreakEvent event) {
        if (shouldBlockForInspect(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    private boolean shouldBlockForInspect(@Nullable Player player) {
        return config.isEnabled()
                && config.isEnableInspectorRightClick()
                && bridge.isInspecting(player);
    }

    // =========================================================================
    // 2. Platzieren & Stacken
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerPlace(SpawnerPlaceEvent event) {
        if (!config.isEnabled() || !config.isLogPlaceAndStack()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }
        pendingPlaces.put(
                player.getUniqueId(),
                new PendingPlace(blockKey(loc), event.getEntityType(), Math.max(1, event.getQuantity()), System.currentTimeMillis())
        );
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSpawnerStackMonitor(SpawnerStackEvent event) {
        if (!config.isEnabled() || !config.isLogPlaceAndStack()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        // BLOCK_PLACE gehoert zum laufenden BlockPlaceEvent (Sneak-Place): bei Cancel faellt Menge auf 1 zurueck
        if (event.getSource() == SpawnerStackEvent.StackSource.BLOCK_PLACE) {
            if (event.isCancelled()) {
                PendingPlace pending = pendingPlaces.get(player.getUniqueId());
                if (pending != null && pending.blockKey.equals(blockKey(loc))) {
                    pending.quantity = 1;
                }
            }
            return;
        }

        if (event.isCancelled()) {
            return;
        }

        int added = event.getNewStackSize() - event.getOldStackSize();
        if (added <= 0) {
            return;
        }

        Block block = loc.getBlock();
        bridge.logBlockPlace(player.getName(), loc, Material.SPAWNER, block.getBlockData());
        Material itemSpawnerMat = resolveItemSpawnerMaterial(loc, event.getEntityType());
        ItemStack spawnerItem = SmartSpawnerReflectionBridge.createSpawnerLogItem(
                event.getEntityType(), itemSpawnerMat, added
        );
        bridge.logContainerAdd(player.getName(), loc, List.of(spawnerItem));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockPlaceFinalize(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        PendingPlace pending = pendingPlaces.remove(player.getUniqueId());
        if (pending == null || event.isCancelled()) {
            return;
        }
        if ((System.currentTimeMillis() - pending.timestampMs) > PENDING_PLACE_TTL_MS) {
            return;
        }
        Location loc = event.getBlock().getLocation();
        if (!pending.blockKey.equals(blockKey(loc))) {
            return;
        }
        if (!config.isEnabled() || !config.isLogPlaceAndStack()) {
            return;
        }

        // CoreProtects BlockPlaceListener loggt den 1x Block-Place in co_block bereits nativ;
        // wir loggen zusaetzlich die exakte Spawner-Stueckzahl (+N spawner) inkl. Typ-Tooltip im Container-Log.
        Material itemSpawnerMat = SmartSpawnerReflectionBridge.extractItemSpawnerMaterial(event.getItemInHand());
        ItemStack spawnerItem = SmartSpawnerReflectionBridge.createSpawnerLogItem(
                pending.entityType, itemSpawnerMat, pending.quantity
        );
        bridge.logContainerAdd(player.getName(), loc, List.of(spawnerItem));
    }

    // =========================================================================
    // 3. Abbauen, GUI-Entfernen & Explosionen
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerPlayerBreak(SpawnerPlayerBreakEvent event) {
        if (!config.isEnabled()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        int brokenAmount = Math.max(1, event.getQuantity());
        String playerName = player.getName();

        if (config.isLogBreakAndRemove()) {
            Block block = loc.getBlock();
            // SmartSpawner bricht BlockBreakEvent ab -> CoreProtect verpasst es ohne unseren Hook
            bridge.logBlockRemoval(playerName, loc, Material.SPAWNER, block.getBlockData());
            Material itemSpawnerMat = resolveItemSpawnerMaterial(loc, event.getEntityType());
            ItemStack spawnerItem = SmartSpawnerReflectionBridge.createSpawnerLogItem(
                    event.getEntityType(), itemSpawnerMat, brokenAmount
            );
            bridge.logContainerRemove(playerName, loc, List.of(spawnerItem));
        }

        // Falls der Spawner vollstaendig abgebaut wird (Reststack <= brokenAmount) und noch Items enthaelt,
        // pruefen wir 2 Ticks spaeter, ob diese nicht bereits ueber Auto-Sell (SpawnerSellEvent) geloggt wurden.
        if (config.isLogBreakLostItems()) {
            Object spawnerData = SmartSpawnerReflectionBridge.getSpawnerDataByLocation(loc);
            int currentStack = SmartSpawnerReflectionBridge.getStackSize(spawnerData);
            if (spawnerData != null && currentStack > 0 && currentStack <= brokenAmount) {
                List<ItemStack> preBreakItems = SmartSpawnerReflectionBridge.snapshotVirtualInventory(spawnerData);
                if (!preBreakItems.isEmpty()) {
                    long breakTimestamp = System.currentTimeMillis();
                    String key = blockKey(loc);
                    Location locCopy = loc.clone();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> {
                        Long lastSell = recentSellTimestamps.get(key);
                        if (lastSell != null && lastSell >= breakTimestamp) {
                            return; // Bereits ueber SpawnerSellEvent (Auto-Sell) geloggt
                        }
                        Object stillPresent = SmartSpawnerReflectionBridge.getSpawnerDataByLocation(locCopy);
                        if (stillPresent != null) {
                            return; // Spawner existiert noch (z. B. Sell noch aktiv oder nicht geloescht)
                        }
                        bridge.logContainerRemove(playerName, locCopy, preBreakItems);
                    }, 2L);
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerRemove(SpawnerRemoveEvent event) {
        if (!config.isEnabled() || !config.isLogBreakAndRemove()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        int removedAmount = Math.max(1, Math.abs(event.getChangeAmount()));
        SpawnerDataDTO dto = SmartSpawnerReflectionBridge.getSpawnerDto(loc);
        EntityType entityType = dto != null ? dto.getEntityType() : null;
        Material itemSpawnerMat = dto != null && dto.isItemSpawner() ? dto.getSpawnedItemMaterial() : null;

        Block block = loc.getBlock();
        bridge.logBlockRemoval(player.getName(), loc, Material.SPAWNER, block.getBlockData());
        ItemStack spawnerItem = SmartSpawnerReflectionBridge.createSpawnerLogItem(
                entityType, itemSpawnerMat, removedAmount
        );
        bridge.logContainerRemove(player.getName(), loc, List.of(spawnerItem));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerExplode(SpawnerExplodeEvent event) {
        if (!config.isEnabled() || !config.isLogExplosions() || !event.isExploded()) {
            return;
        }
        Location loc = event.getLocation();
        if (loc == null || loc.getWorld() == null) {
            return;
        }

        String actor = resolveExplosionActor(event.getEntity());
        int quantity = Math.max(1, event.getQuantity());
        Material itemSpawnerMat = resolveItemSpawnerMaterial(loc, event.getEntityType());
        ItemStack spawnerItem = SmartSpawnerReflectionBridge.createSpawnerLogItem(
                event.getEntityType(), itemSpawnerMat, quantity
        );
        bridge.logContainerRemove(actor, loc, List.of(spawnerItem));
    }

    // =========================================================================
    // 4. Item-Entnahmen im Storage-GUI (Einzelklick, Take-All, Drop-All, Sell-All)
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStorageInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        InventoryHolder holder = event.getInventory().getHolder(false);
        if (!SmartSpawnerReflectionBridge.isStoragePageHolder(holder)) {
            return;
        }
        Object spawnerData = SmartSpawnerReflectionBridge.extractSpawnerData(holder);
        Location spawnerLoc = SmartSpawnerReflectionBridge.getSpawnerLocation(spawnerData);
        if (spawnerLoc == null || spawnerLoc.getWorld() == null) {
            return;
        }
        storageSessions.put(
                player.getUniqueId(),
                new StorageSession(spawnerLoc.clone(), InventoryDiffCalculator.snapshotPlayerStorage(player.getInventory()))
        );
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEntityPickupWhileStorageOpen(EntityPickupItemEvent event) {
        if (!(event.getEntity() instanceof Player player)) {
            return;
        }
        StorageSession session = storageSessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        // Direkt aktualisieren, damit aufgesammelte Boden-Items nicht als Spawner-Entnahme gezaehlt werden
        InventoryDiffCalculator.addItemToMap(session.lastPlayerStorage, event.getItem().getItemStack());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDropWhileStorageOpen(PlayerDropItemEvent event) {
        Player player = event.getPlayer();
        StorageSession session = storageSessions.get(player.getUniqueId());
        if (session == null) {
            return;
        }
        session.lastPlayerStorage = InventoryDiffCalculator.snapshotPlayerStorage(player.getInventory());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerTakeAll(SpawnerTakeAllEvent event) {
        if (!config.isEnabled() || !config.isLogTakeAll()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        // SpawnerTakeAllEvent feuert innerhalb von SpawnerStorageAction.onInventoryClick (LOWEST)
        // UNMITTELBAR VOR transferItems(...). Wir sichern hier den Vorher-Zustand des Spielerinventars
        // und berechnen in onStorageInventoryClick (MONITOR) die exakt tatsaechlich aufgenommene Menge.
        Map<InventoryDiffCalculator.ItemKey, Long> beforeSnapshot =
                InventoryDiffCalculator.snapshotPlayerStorage(player.getInventory());
        StorageSession session = storageSessions.computeIfAbsent(
                player.getUniqueId(),
                ignored -> new StorageSession(loc.clone(), beforeSnapshot)
        );
        session.pendingTakeAllLocation = loc.clone();
        session.beforeTakeAllPlayerStorage = beforeSnapshot;
    }

    /**
     * {@code ignoreCancelled = false} ist bewusst notwendig, da SmartSpawners
     * {@code SpawnerStorageAction} jedes {@link InventoryClickEvent} auf {@code LOWEST} abbricht
     * und die Items direkt zwischen {@code VirtualInventory} und Spielerinventar transferiert.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onStorageInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        InventoryHolder holder = event.getInventory().getHolder(false);
        if (!SmartSpawnerReflectionBridge.isStoragePageHolder(holder)) {
            return;
        }

        StorageSession session = storageSessions.get(player.getUniqueId());
        if (session == null) {
            Object spawnerData = SmartSpawnerReflectionBridge.extractSpawnerData(holder);
            Location spawnerLoc = SmartSpawnerReflectionBridge.getSpawnerLocation(spawnerData);
            if (spawnerLoc == null || spawnerLoc.getWorld() == null) {
                return;
            }
            session = new StorageSession(spawnerLoc.clone(), InventoryDiffCalculator.snapshotPlayerStorage(player.getInventory()));
            storageSessions.put(player.getUniqueId(), session);
            return;
        }

        Map<InventoryDiffCalculator.ItemKey, Long> afterSnapshot =
                InventoryDiffCalculator.snapshotPlayerStorage(player.getInventory());

        // Fall A: Take-All wurde in diesem Klick ausgefuehrt -> exakte Differenz loggen
        if (session.pendingTakeAllLocation != null) {
            Location takeAllLoc = session.pendingTakeAllLocation;
            Map<InventoryDiffCalculator.ItemKey, Long> beforeTakeAll = session.beforeTakeAllPlayerStorage;
            session.pendingTakeAllLocation = null;
            session.beforeTakeAllPlayerStorage = null;

            if (config.isEnabled() && config.isLogTakeAll() && beforeTakeAll != null) {
                List<ItemStack> actuallyTaken = InventoryDiffCalculator.computePositiveItemDiff(beforeTakeAll, afterSnapshot);
                if (!actuallyTaken.isEmpty()) {
                    bridge.logContainerRemove(player.getName(), takeAllLoc, actuallyTaken);
                }
            }
            session.lastPlayerStorage = afterSnapshot;
            return;
        }

        // Fall B: Klick auf einen Storage-Item-Slot (0..44) -> Einzel-/Halb-/Full-Stack-Entnahme
        int rawSlot = event.getRawSlot();
        if (rawSlot >= 0 && rawSlot < STORAGE_ITEM_SLOTS && config.isEnabled() && config.isLogStorageClicks()) {
            List<ItemStack> actuallyTaken =
                    InventoryDiffCalculator.computePositiveItemDiff(session.lastPlayerStorage, afterSnapshot);
            if (!actuallyTaken.isEmpty()) {
                bridge.logContainerRemove(player.getName(), session.spawnerLocation, actuallyTaken);
            }
        }

        session.lastPlayerStorage = afterSnapshot;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onStorageInventoryClose(InventoryCloseEvent event) {
        if (SmartSpawnerReflectionBridge.isStoragePageHolder(event.getInventory().getHolder(false))) {
            storageSessions.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerDropAll(SpawnerDropAllEvent event) {
        if (!config.isEnabled() || !config.isLogDropAll()) {
            return;
        }
        Player player = event.getPlayer();
        Location loc = event.getLocation();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        List<ItemStack> consolidated = InventoryDiffCalculator.consolidateItems(event.getItems());
        if (!consolidated.isEmpty()) {
            bridge.logContainerRemove(player.getName(), loc, consolidated);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerSell(SpawnerSellEvent event) {
        Location loc = event.getLocation();
        if (loc != null && loc.getWorld() != null) {
            long now = System.currentTimeMillis();
            recentSellTimestamps.put(blockKey(loc), now);
            pruneOldEntries(recentSellTimestamps, now, RECENT_SELL_TTL_MS);
        }

        if (!config.isEnabled() || !config.isLogSellAll()) {
            return;
        }
        Player player = event.getPlayer();
        if (player == null || loc == null || loc.getWorld() == null) {
            return;
        }

        List<ItemStack> consolidated = InventoryDiffCalculator.consolidateItems(event.getItems());
        if (!consolidated.isEmpty()) {
            bridge.logContainerRemove(player.getName(), loc, consolidated);
        }
    }

    // =========================================================================
    // 5. Interaktionen (GUI-Oeffnung, XP-Claim, Spawn-Egg-Wechsel)
    // =========================================================================

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerOpenGui(SpawnerOpenGUIEvent event) {
        if (event.isRefresh()) {
            return;
        }
        logDebouncedInteraction(event.getPlayer(), event.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerExpClaim(SpawnerExpClaimEvent event) {
        if (event.getExpAmount() <= 0L) {
            return;
        }
        logDebouncedInteraction(event.getPlayer(), event.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpawnerEggChange(SpawnerEggChangeEvent event) {
        logDebouncedInteraction(event.getPlayer(), event.getLocation());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        storageSessions.remove(uuid);
        pendingPlaces.remove(uuid);
    }

    private void logDebouncedInteraction(@Nullable Player player, @Nullable Location loc) {
        if (!config.isEnabled() || !config.isLogInteractions() || player == null || loc == null || loc.getWorld() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        String key = player.getUniqueId() + ":" + blockKey(loc);
        Long last = lastInteractionTimestamps.get(key);
        if (last != null && (now - last) < INTERACTION_DEBOUNCE_MS) {
            return;
        }
        lastInteractionTimestamps.put(key, now);
        if (lastInteractionTimestamps.size() > 512) {
            pruneOldEntries(lastInteractionTimestamps, now, INTERACTION_DEBOUNCE_MS * 10L);
        }
        bridge.logInteraction(player.getName(), loc);
    }

    private static @Nullable Material resolveItemSpawnerMaterial(Location loc, @Nullable EntityType entityType) {
        if (entityType != null && entityType != EntityType.ITEM) {
            return null;
        }
        SpawnerDataDTO dto = SmartSpawnerReflectionBridge.getSpawnerDto(loc);
        return (dto != null && dto.isItemSpawner()) ? dto.getSpawnedItemMaterial() : null;
    }

    static String resolveExplosionActor(@Nullable Entity entity) {
        if (entity == null) {
            return "#explosion";
        }
        EntityType type = entity.getType();
        if (type == EntityType.TNT || type == EntityType.TNT_MINECART) {
            return "#tnt";
        }
        return "#" + type.name().toLowerCase(Locale.ROOT);
    }

    static String blockKey(Location loc) {
        String worldName = loc.getWorld() != null ? loc.getWorld().getName() : "unknown";
        return worldName + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
    }

    private static void pruneOldEntries(Map<String, Long> map, long now, long ttlMs) {
        map.entrySet().removeIf(entry -> (now - entry.getValue()) > ttlMs);
    }

    private static final class StorageSession {
        private final Location spawnerLocation;
        private Map<InventoryDiffCalculator.ItemKey, Long> lastPlayerStorage;
        private @Nullable Location pendingTakeAllLocation;
        private @Nullable Map<InventoryDiffCalculator.ItemKey, Long> beforeTakeAllPlayerStorage;

        private StorageSession(Location spawnerLocation, Map<InventoryDiffCalculator.ItemKey, Long> initialStorage) {
            this.spawnerLocation = spawnerLocation;
            this.lastPlayerStorage = initialStorage;
        }
    }

    private static final class PendingPlace {
        private final String blockKey;
        private final @Nullable EntityType entityType;
        private int quantity;
        private final long timestampMs;

        private PendingPlace(String blockKey, @Nullable EntityType entityType, int quantity, long timestampMs) {
            this.blockKey = blockKey;
            this.entityType = entityType;
            this.quantity = quantity;
            this.timestampMs = timestampMs;
        }
    }
}
