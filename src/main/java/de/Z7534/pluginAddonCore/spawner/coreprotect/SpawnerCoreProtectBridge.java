package de.Z7534.pluginAddonCore.spawner.coreprotect;

import net.coreprotect.CoreProtect;
import net.coreprotect.CoreProtectAPI;
import net.coreprotect.config.Config;
import net.coreprotect.config.ConfigHandler;
import net.coreprotect.consumer.Queue;
import net.coreprotect.model.BlockGroup;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Isolierte Bruecke zu CoreProtect (API + Container-Queue), kompatibel mit CoreProtect 22.x bis 25.x.
 * <p>
 * Wird nur instanziiert, wenn das CoreProtect-Plugin auf dem Server vorhanden ist.
 * <ul>
 *     <li>Block-Platzierungen, -Entfernungen &amp; Interaktionen laufen ueber die offizielle {@link CoreProtectAPI}.</li>
 *     <li>Virtuelle Spawner-Container-Transaktionen ({@code -item} / {@code +item} in {@code co_container})
 *         werden ueber CoreProtects Container-Queue geschrieben, sodass {@code /co inspect} (Rechtsklick)
 *         und {@code /co lookup a:container} alle SmartSpawner-Entnahmen exakt wie bei echten Kisten anzeigen.</li>
 * </ul>
 */
public final class SpawnerCoreProtectBridge {

    private final Logger logger;

    private final @Nullable Method inventoryChangeQueueContainerBreak;
    private final @Nullable Method hopperGetLoggingId;
    private final @Nullable Method hopperGetTransactionId;
    private final @Nullable Method hopperSynchronizeTransaction;
    private final boolean modernContainerPayload;

    private boolean registeredSpawnerAsContainer = false;

    public SpawnerCoreProtectBridge(Logger logger) {
        this.logger = logger;

        Method invBreak = null;
        try {
            Class<?> invListenerCls = Class.forName("net.coreprotect.listener.player.InventoryChangeListener");
            invBreak = invListenerCls.getMethod(
                    "queueContainerBreak",
                    String.class, Location.class, Material.class, ItemStack[].class
            );
        } catch (Throwable ignored) {
        }
        this.inventoryChangeQueueContainerBreak = invBreak;

        Method loggingId = null;
        Method txId = null;
        Method syncTx = null;
        try {
            Class<?> hopperUtilsCls = Class.forName("net.coreprotect.utility.HopperTransactionUtils");
            loggingId = hopperUtilsCls.getMethod("getLoggingId", String.class, Material.class, Location.class);
            txId = hopperUtilsCls.getMethod("getTransactionId", String.class, Material.class, Location.class);
            syncTx = hopperUtilsCls.getMethod("synchronizeTransaction", String.class, Runnable.class);
        } catch (Throwable ignored) {
        }
        this.hopperGetLoggingId = loggingId;
        this.hopperGetTransactionId = txId;
        this.hopperSynchronizeTransaction = syncTx;
        this.modernContainerPayload = (loggingId != null);
    }

    private @Nullable CoreProtectAPI getApi() {
        Plugin plugin = Bukkit.getPluginManager().getPlugin("CoreProtect");
        if (!(plugin instanceof CoreProtect coreProtect) || !plugin.isEnabled()) {
            return null;
        }
        CoreProtectAPI api = coreProtect.getAPI();
        if (api == null || !api.isEnabled()) {
            return null;
        }
        return api;
    }

    public boolean isAvailable() {
        return getApi() != null;
    }

    public int getApiVersion() {
        CoreProtectAPI api = getApi();
        return api != null ? api.APIVersion() : -1;
    }

    /**
     * Registriert oder deregistriert {@link Material#SPAWNER} in CoreProtects {@link BlockGroup#CONTAINERS},
     * damit Rechtsklick mit {@code /co inspect} direkt die Container-Transaktionen des Spawners anzeigt
     * (Linksklick zeigt weiterhin das Block-Log).
     */
    public synchronized void setSpawnerContainerInspectEnabled(boolean enabled) {
        try {
            if (BlockGroup.CONTAINERS == null) {
                return;
            }
            if (enabled) {
                if (!BlockGroup.CONTAINERS.contains(Material.SPAWNER)) {
                    BlockGroup.CONTAINERS.add(Material.SPAWNER);
                    registeredSpawnerAsContainer = true;
                }
            } else if (registeredSpawnerAsContainer) {
                BlockGroup.CONTAINERS.remove(Material.SPAWNER);
                registeredSpawnerAsContainer = false;
            }
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Konnte Material.SPAWNER nicht in CoreProtect BlockGroup.CONTAINERS aktualisieren", t);
        }
    }

    public void shutdown() {
        setSpawnerContainerInspectEnabled(false);
    }

    /**
     * Prueft, ob der Spieler aktuell den CoreProtect-Inspektor ({@code /co i}) aktiv hat.
     */
    public boolean isInspecting(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        try {
            if (ConfigHandler.inspecting == null) {
                return false;
            }
            return Boolean.TRUE.equals(ConfigHandler.inspecting.get(player.getName()))
                    && player.hasPermission("coreprotect.inspect");
        } catch (Throwable ignored) {
            return false;
        }
    }

    public boolean logBlockPlace(String user, Location location, Material type, @Nullable BlockData blockData) {
        CoreProtectAPI api = getApi();
        if (api == null || isInvalidInput(user, location) || type == null) {
            return false;
        }
        try {
            BlockData data = blockData != null ? blockData : Bukkit.createBlockData(type);
            return api.logPlacement(user, normalizeBlockLocation(location), type, data);
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Fehler beim CoreProtect Block-Place-Log fuer " + user, t);
            return false;
        }
    }

    public boolean logBlockRemoval(String user, Location location, Material type, @Nullable BlockData blockData) {
        CoreProtectAPI api = getApi();
        if (api == null || isInvalidInput(user, location) || type == null) {
            return false;
        }
        try {
            BlockData data = blockData != null ? blockData : Bukkit.createBlockData(type);
            return api.logRemoval(user, normalizeBlockLocation(location), type, data);
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Fehler beim CoreProtect Block-Removal-Log fuer " + user, t);
            return false;
        }
    }

    public boolean logInteraction(String user, Location location) {
        CoreProtectAPI api = getApi();
        if (api == null || isInvalidInput(user, location)) {
            return false;
        }
        try {
            return api.logInteraction(user, normalizeBlockLocation(location));
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Fehler beim CoreProtect Interaction-Log fuer " + user, t);
            return false;
        }
    }

    /**
     * Loggt entnommene Items ({@code -amount item}, Action {@code 0}) direkt in CoreProtects {@code co_container}.
     */
    public boolean logContainerRemove(String user, Location location, Collection<ItemStack> removedItems) {
        if (!isAvailable() || isInvalidInput(user, location) || removedItems == null || removedItems.isEmpty()) {
            return false;
        }
        Location blockLoc = normalizeBlockLocation(location);
        if (!isItemTransactionsEnabled(blockLoc.getWorld())) {
            return false;
        }

        ItemStack[] payload = sanitizeItemArray(removedItems);
        if (payload.length == 0) {
            return false;
        }

        try {
            if (inventoryChangeQueueContainerBreak != null) {
                inventoryChangeQueueContainerBreak.invoke(null, user, blockLoc, Material.SPAWNER, payload);
            } else {
                QueueBridge.queueRemove(user, blockLoc, Material.SPAWNER, payload);
            }
            return true;
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Fehler beim CoreProtect Container-Remove-Log fuer " + user, t);
            return false;
        }
    }

    /**
     * Loggt hinzugefuegte Items ({@code +amount item}, Action {@code 1}, z. B. Spawner-Stacking)
     * direkt in CoreProtects {@code co_container}.
     */
    public boolean logContainerAdd(String user, Location location, Collection<ItemStack> addedItems) {
        if (!isAvailable() || isInvalidInput(user, location) || addedItems == null || addedItems.isEmpty()) {
            return false;
        }
        Location blockLoc = normalizeBlockLocation(location);
        if (!isItemTransactionsEnabled(blockLoc.getWorld())) {
            return false;
        }

        ItemStack[] payload = sanitizeItemArray(addedItems);
        if (payload.length == 0) {
            return false;
        }

        try {
            String loggingId = resolveLoggingId(user, blockLoc);
            Object inventoryPayload = modernContainerPayload ? payload : createSnapshotInventory(payload);
            Runnable queueAction = () -> {
                List<ItemStack[]> snapshots = ConfigHandler.oldContainer.computeIfAbsent(
                        loggingId,
                        ignored -> Collections.synchronizedList(new ArrayList<>())
                );
                synchronized (snapshots) {
                    snapshots.add(new ItemStack[0]);
                }
                int chestId = QueueBridge.nextChestId(loggingId);
                QueueBridge.queueTransaction(user, blockLoc, Material.SPAWNER, inventoryPayload, chestId);
            };

            if (hopperSynchronizeTransaction != null && hopperGetTransactionId != null) {
                String txId = (String) hopperGetTransactionId.invoke(null, user, Material.SPAWNER, blockLoc);
                hopperSynchronizeTransaction.invoke(null, txId, queueAction);
            } else {
                synchronized (QueueBridge.class) {
                    queueAction.run();
                }
            }
            return true;
        } catch (Throwable t) {
            logger.log(Level.WARNING, "Fehler beim CoreProtect Container-Add-Log fuer " + user, t);
            return false;
        }
    }

    private String resolveLoggingId(String user, Location loc) {
        if (hopperGetLoggingId != null) {
            try {
                Object result = hopperGetLoggingId.invoke(null, user, Material.SPAWNER, loc);
                if (result instanceof String id && !id.isEmpty()) {
                    return id;
                }
            } catch (Throwable ignored) {
            }
        }
        return user.toLowerCase(Locale.ROOT) + "." + loc.getBlockX() + "." + loc.getBlockY() + "." + loc.getBlockZ();
    }

    private boolean isItemTransactionsEnabled(@Nullable World world) {
        if (world == null) {
            return false;
        }
        try {
            Config cfg = Config.getConfig(world);
            return cfg == null || cfg.ITEM_TRANSACTIONS;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isInvalidInput(@Nullable String user, @Nullable Location location) {
        return user == null || user.isBlank() || location == null || location.getWorld() == null;
    }

    private static Location normalizeBlockLocation(Location location) {
        return new Location(location.getWorld(), location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    static ItemStack[] sanitizeItemArray(Collection<ItemStack> items) {
        List<ItemStack> valid = new ArrayList<>(items.size());
        for (ItemStack item : items) {
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
                continue;
            }
            valid.add(item.clone());
        }
        return valid.toArray(new ItemStack[0]);
    }

    /**
     * Minimaler {@link Inventory}-Proxy fuer aeltere CoreProtect-Versionen (22.x/23.x),
     * in denen {@code ContainerLogger.log} das Payload-Objekt auf {@link Inventory} castet.
     */
    private static Inventory createSnapshotInventory(ItemStack[] snapshot) {
        return (Inventory) Proxy.newProxyInstance(
                Inventory.class.getClassLoader(),
                new Class<?>[]{Inventory.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getContents", "getStorageContents" -> snapshot;
                    case "getSize" -> snapshot.length;
                    case "isEmpty" -> snapshot.length == 0;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> args != null && args.length == 1 && proxy == args[0];
                    case "toString" -> "SmartSpawnerSnapshotInventory[" + snapshot.length + "]";
                    default -> defaultReturnValue(method.getReturnType());
                }
        );
    }

    private static @Nullable Object defaultReturnValue(Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) return false;
        if (type == int.class) return 0;
        if (type == long.class) return 0L;
        if (type == double.class) return 0.0;
        if (type == float.class) return 0.0f;
        if (type == short.class) return (short) 0;
        if (type == byte.class) return (byte) 0;
        if (type == char.class) return '\0';
        return null;
    }

    /**
     * Direkter Zugriff auf die {@code protected static}-Methoden von {@link Queue}
     * (identische Signaturen ueber CoreProtect 22.x–25.x).
     */
    private static final class QueueBridge extends Queue {

        private static void queueRemove(String user, Location location, Material type, ItemStack[] items) {
            Queue.queueContainerBreak(user, location, type, items);
        }

        private static int nextChestId(String loggingId) {
            return Queue.getChestId(loggingId);
        }

        private static void queueTransaction(
                String user,
                Location location,
                Material type,
                Object inventoryPayload,
                int chestId
        ) {
            Queue.queueContainerTransaction(user, location, type, inventoryPayload, chestId);
        }
    }
}
