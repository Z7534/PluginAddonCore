package de.Z7534.pluginAddonCore.chestshop.storage;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.WallSign;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Verwaltet die Registrierung, Container-Aufloesung (inkl. Doppelkisten) und
 * atomare YAML-Persistenz aller PhoenixShop-ChestShop-Erweiterungsspeicher.
 */
public final class ChestShopStorageManager {

    private static final BlockFace[] HORIZONTAL_FACES = {
            BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
    };

    private final PluginAddonCore plugin;
    private final File storageFile;

    private final Map<String, ChestShopRecord> recordsBySignKey = new HashMap<>();
    private final Map<String, ChestShopRecord> recordsByContainerKey = new HashMap<>();

    private boolean dirty = false;

    public ChestShopStorageManager(PluginAddonCore plugin) {
        this.plugin = plugin;
        this.storageFile = new File(plugin.getDataFolder(), "chestshops.yml");
    }

    public void load() {
        recordsBySignKey.clear();
        recordsByContainerKey.clear();
        dirty = false;

        if (!storageFile.isFile()) {
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(storageFile);
        ConfigurationSection shopsSection = yaml.getConfigurationSection("shops");
        if (shopsSection == null) {
            return;
        }

        int loaded = 0;
        for (String key : shopsSection.getKeys(false)) {
            ConfigurationSection sec = shopsSection.getConfigurationSection(key);
            if (sec == null) {
                continue;
            }

            String signKey = sec.getString("sign-key", decodeYamlKey(key));
            String containerKey = sec.getString("container-key", "");
            if (signKey == null || signKey.isBlank() || containerKey == null || containerKey.isBlank()) {
                continue;
            }

            ChestShopRecord record = new ChestShopRecord(signKey, containerKey);

            String ownerUuidRaw = sec.getString("owner-uuid");
            if (ownerUuidRaw != null && !ownerUuidRaw.isBlank()) {
                try {
                    record.setOwnerUuid(UUID.fromString(ownerUuidRaw));
                } catch (IllegalArgumentException ignored) {
                }
            }
            record.setOwnerName(sec.getString("owner-name"));
            record.setCachedMaxPages(sec.getInt("cached-max-pages", 1));
            record.setMode(sec.getString("mode", "UNKNOWN"));
            record.setAdminShop(sec.getBoolean("admin-shop", false));

            ItemStack shopItem = sec.getItemStack("shop-item");
            if (shopItem != null) {
                record.setShopItem(shopItem);
            }
            ItemStack paymentItem = sec.getItemStack("payment-item");
            if (paymentItem != null) {
                record.setPaymentItem(paymentItem);
            }

            ConfigurationSection extraSec = sec.getConfigurationSection("extra-slots");
            if (extraSec != null) {
                for (String slotKey : extraSec.getKeys(false)) {
                    try {
                        int index = Integer.parseInt(slotKey);
                        ItemStack stack = extraSec.getItemStack(slotKey);
                        if (index >= 0 && stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                            record.setExtraSlot(index, stack);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }

            recordsBySignKey.put(signKey, record);
            recordsByContainerKey.put(containerKey, record);
            loaded++;
        }

        if (loaded > 0) {
            plugin.getLogger().info("ChestShop-Speicher geladen: " + loaded + " Shop(s).");
        }
    }

    public void markDirty() {
        this.dirty = true;
    }

    public void saveIfDirty() {
        if (dirty) {
            saveNow();
        }
    }

    /**
     * Speichert alle ChestShop-Datensaetze atomar (ueber temporaere Datei + Replace),
     * damit ein Absturz waehrend des Schreibvorgangs niemals Daten beschaedigt.
     */
    public void saveNow() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            plugin.getLogger().warning("Konnte Plugin-Datenordner nicht erstellen: " + plugin.getDataFolder());
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        for (ChestShopRecord record : recordsBySignKey.values()) {
            record.cleanupEmptyExtraSlots();
            String yamlKey = encodeYamlKey(record.getSignKey());
            String path = "shops." + yamlKey + ".";

            yaml.set(path + "sign-key", record.getSignKey());
            yaml.set(path + "container-key", record.getContainerKey());
            if (record.getOwnerUuid() != null) {
                yaml.set(path + "owner-uuid", record.getOwnerUuid().toString());
            }
            if (record.getOwnerName() != null) {
                yaml.set(path + "owner-name", record.getOwnerName());
            }
            yaml.set(path + "cached-max-pages", record.getCachedMaxPages());
            yaml.set(path + "mode", record.getMode());
            yaml.set(path + "admin-shop", record.isAdminShop());
            if (record.getShopItem() != null) {
                yaml.set(path + "shop-item", record.getShopItem());
            }
            if (record.getPaymentItem() != null) {
                yaml.set(path + "payment-item", record.getPaymentItem());
            }

            for (Map.Entry<Integer, ItemStack> entry : record.getExtraSlots().entrySet()) {
                yaml.set(path + "extra-slots." + entry.getKey(), entry.getValue());
            }
        }

        File tempFile = new File(plugin.getDataFolder(), "chestshops.yml.tmp");
        try {
            yaml.save(tempFile);
            try {
                Files.move(tempFile.toPath(), storageFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(tempFile.toPath(), storageFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().severe("Fehler beim Speichern von chestshops.yml: " + e.getMessage());
        }
    }

    public @Nullable ChestShopRecord getBySignLocation(@Nullable Location signLocation) {
        if (signLocation == null || signLocation.getWorld() == null) {
            return null;
        }
        return recordsBySignKey.get(toLocationKey(signLocation));
    }

    public @Nullable ChestShopRecord getBySignKey(@Nullable String signKey) {
        if (signKey == null) {
            return null;
        }
        return recordsBySignKey.get(signKey);
    }

    /**
     * Sucht einen ChestShop-Datensatz fuer einen Container-Block (prueft bei Doppelkisten automatisch beide Haelften).
     */
    public @Nullable ChestShopRecord findByContainerBlock(@Nullable Block containerBlock) {
        if (containerBlock == null) {
            return null;
        }

        ChestShopRecord direct = recordsByContainerKey.get(toLocationKey(containerBlock.getLocation()));
        if (direct != null) {
            return direct;
        }

        for (Block half : getContainerBlocks(containerBlock)) {
            ChestShopRecord found = recordsByContainerKey.get(toLocationKey(half.getLocation()));
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    public @Nullable ChestShopRecord findByInventory(@Nullable Inventory inventory) {
        if (inventory == null) {
            return null;
        }
        Block block = extractContainerBlock(inventory);
        return block != null ? findByContainerBlock(block) : null;
    }

    /**
     * Registriert oder aktualisiert einen ChestShop anhand der Schild-Position.
     */
    public @Nullable ChestShopRecord getOrCreateBySignLocation(
            Location signLocation,
            @Nullable UUID ownerUuid,
            @Nullable String ownerName,
            @Nullable ItemStack shopItem,
            @Nullable String mode,
            @Nullable ItemStack paymentItem,
            boolean adminShop,
            int resolvedPages
    ) {
        if (signLocation == null || signLocation.getWorld() == null) {
            return null;
        }

        Block containerBlock = resolveContainerBlockFromSign(signLocation);
        if (containerBlock == null || isUnsupportedContainer(containerBlock)) {
            return null;
        }

        String signKey = toLocationKey(signLocation);
        String containerKey = toLocationKey(containerBlock.getLocation());

        ChestShopRecord record = recordsBySignKey.get(signKey);
        if (record == null) {
            record = new ChestShopRecord(signKey, containerKey);
            recordsBySignKey.put(signKey, record);
            recordsByContainerKey.put(containerKey, record);
        } else if (!record.getContainerKey().equals(containerKey)) {
            recordsByContainerKey.remove(record.getContainerKey(), record);
            record.setContainerKey(containerKey);
            recordsByContainerKey.put(containerKey, record);
        }

        if (ownerUuid != null) {
            record.setOwnerUuid(ownerUuid);
        }
        if (ownerName != null && !ownerName.isBlank()) {
            record.setOwnerName(ownerName);
        }
        if (shopItem != null && !shopItem.getType().isAir()) {
            record.setShopItem(shopItem);
        }
        if (mode != null && !mode.isBlank()) {
            record.setMode(mode);
        }
        if (paymentItem != null && !paymentItem.getType().isAir()) {
            record.setPaymentItem(paymentItem);
        }
        record.setAdminShop(adminShop);
        if (resolvedPages > 0) {
            record.setCachedMaxPages(resolvedPages);
        }

        markDirty();
        return record;
    }

    /**
     * Versucht, einen bereits existierenden PhoenixShop-ChestShop (der vor Installation
     * von PluginAddonCore erstellt wurde) ueber PDC-Marker am angebrachten Schild oder
     * Container automatisch zu erkennen und zu registrieren.
     */
    public @Nullable ChestShopRecord detectAndRegisterExistingShop(Block containerBlock, @Nullable UUID fallbackOwnerUuid, @Nullable String fallbackOwnerName) {
        if (containerBlock == null || isUnsupportedContainer(containerBlock)) {
            return null;
        }

        ChestShopRecord existing = findByContainerBlock(containerBlock);
        if (existing != null) {
            return existing;
        }

        List<Block> halves = getContainerBlocks(containerBlock);
        for (Block half : halves) {
            boolean containerHasPhoenixTag = hasPhoenixShopPdc(half.getState());
            for (BlockFace face : HORIZONTAL_FACES) {
                Block adjacent = half.getRelative(face);
                BlockData data = adjacent.getBlockData();
                if (!(data instanceof WallSign wallSign)) {
                    continue;
                }
                if (!adjacent.getRelative(wallSign.getFacing().getOppositeFace()).equals(half)) {
                    continue;
                }

                BlockState signState = adjacent.getState();
                if (containerHasPhoenixTag || hasPhoenixShopPdc(signState)) {
                    String signKey = toLocationKey(adjacent.getLocation());
                    String containerKey = toLocationKey(half.getLocation());
                    ChestShopRecord record = new ChestShopRecord(signKey, containerKey);
                    record.setOwnerUuid(fallbackOwnerUuid);
                    record.setOwnerName(fallbackOwnerName);
                    recordsBySignKey.put(signKey, record);
                    recordsByContainerKey.put(containerKey, record);
                    markDirty();
                    return record;
                }
            }
        }
        return null;
    }

    public @Nullable ChestShopRecord removeBySignLocation(Location signLocation) {
        if (signLocation == null || signLocation.getWorld() == null) {
            return null;
        }
        String signKey = toLocationKey(signLocation);
        ChestShopRecord removed = recordsBySignKey.remove(signKey);
        if (removed != null) {
            recordsByContainerKey.remove(removed.getContainerKey(), removed);
            markDirty();
        }
        return removed;
    }

    public @Nullable ChestShopRecord removeRecord(ChestShopRecord record) {
        if (record == null) {
            return null;
        }
        ChestShopRecord removed = recordsBySignKey.remove(record.getSignKey());
        recordsByContainerKey.remove(record.getContainerKey(), record);
        if (removed != null) {
            markDirty();
        }
        return removed;
    }

    public Collection<ChestShopRecord> getAllRecords() {
        return recordsBySignKey.values();
    }

    /**
     * Droppt alle Items aus {@code extraSlots} sicher an der Container-Position
     * und leert die Extra-Slots anschliessend.
     */
    public int dropExtraItems(ChestShopRecord record, @Nullable Location preferredDropLocation) {
        record.cleanupEmptyExtraSlots();
        if (!record.hasExtraItems()) {
            return 0;
        }

        Location dropLoc = preferredDropLocation;
        if (dropLoc == null || dropLoc.getWorld() == null) {
            dropLoc = fromLocationKey(record.getContainerKey());
        }
        if (dropLoc == null || dropLoc.getWorld() == null) {
            dropLoc = fromLocationKey(record.getSignKey());
        }
        if (dropLoc == null || dropLoc.getWorld() == null) {
            return 0;
        }

        Location centered = dropLoc.getBlock().getLocation().add(0.5, 0.5, 0.5);
        World world = centered.getWorld();
        if (world == null) {
            return 0;
        }

        int totalDropped = 0;
        for (ItemStack item : record.copyExtraSlotsSnapshot().values()) {
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                totalDropped += item.getAmount();
                world.dropItemNaturally(centered, item);
            }
        }
        record.getExtraSlots().clear();
        markDirty();
        return totalDropped;
    }

    /**
     * Loest das physische {@link Inventory} (inkl. Doppelkisten-Inventar) fuer einen Datensatz auf.
     */
    public @Nullable Inventory resolvePhysicalInventory(ChestShopRecord record) {
        Location containerLoc = fromLocationKey(record.getContainerKey());
        if (containerLoc == null || containerLoc.getWorld() == null) {
            return null;
        }
        if (!containerLoc.getWorld().isChunkLoaded(containerLoc.getBlockX() >> 4, containerLoc.getBlockZ() >> 4)) {
            return null;
        }
        Block block = containerLoc.getBlock();
        if (isUnsupportedContainer(block)) {
            return null;
        }
        if (block.getState() instanceof Container container) {
            return container.getInventory();
        }
        return null;
    }

    public static @Nullable Block resolveContainerBlockFromSign(Location signLocation) {
        if (signLocation == null || signLocation.getWorld() == null) {
            return null;
        }
        Block signBlock = signLocation.getBlock();
        BlockData data = signBlock.getBlockData();
        if (data instanceof WallSign wallSign) {
            Block attached = signBlock.getRelative(wallSign.getFacing().getOppositeFace());
            if (isSupportedContainer(attached)) {
                return attached;
            }
        }

        Block below = signBlock.getRelative(BlockFace.DOWN);
        if (isSupportedContainer(below)) {
            return below;
        }

        for (BlockFace face : HORIZONTAL_FACES) {
            Block rel = signBlock.getRelative(face);
            if (isSupportedContainer(rel)) {
                return rel;
            }
        }
        return null;
    }

    public static boolean isSupportedContainer(@Nullable Block block) {
        if (block == null || isUnsupportedContainer(block)) {
            return false;
        }
        return block.getState() instanceof Container;
    }

    public static boolean isUnsupportedContainer(@Nullable Block block) {
        if (block == null) {
            return true;
        }
        Material type = block.getType();
        return type == Material.ENDER_CHEST || type.isAir();
    }

    public static List<Block> getContainerBlocks(Block containerBlock) {
        List<Block> result = new ArrayList<>(2);
        result.add(containerBlock);
        if (containerBlock.getState() instanceof Container container) {
            InventoryHolder holder = container.getInventory().getHolder();
            if (holder instanceof DoubleChest doubleChest) {
                addHalfIfPresent(result, doubleChest.getLeftSide());
                addHalfIfPresent(result, doubleChest.getRightSide());
            }
        }
        return result;
    }

    private static void addHalfIfPresent(List<Block> list, @Nullable InventoryHolder side) {
        if (side instanceof Container sideContainer) {
            Block sideBlock = sideContainer.getBlock();
            if (!list.contains(sideBlock)) {
                list.add(sideBlock);
            }
        }
    }

    public static @Nullable Block extractContainerBlock(Inventory inventory) {
        InventoryHolder holder = inventory.getHolder();
        if (holder instanceof Container container) {
            return container.getBlock();
        }
        if (holder instanceof DoubleChest doubleChest) {
            if (doubleChest.getLeftSide() instanceof Container left) {
                return left.getBlock();
            }
            if (doubleChest.getRightSide() instanceof Container right) {
                return right.getBlock();
            }
        }
        Location loc = inventory.getLocation();
        return loc != null ? loc.getBlock() : null;
    }

    private static boolean hasPhoenixShopPdc(BlockState state) {
        if (state instanceof org.bukkit.block.TileState tileState) {
            PersistentDataContainer pdc = tileState.getPersistentDataContainer();
            for (NamespacedKey key : pdc.getKeys()) {
                String ns = key.getNamespace().toLowerCase(Locale.ROOT);
                if (ns.contains("phoenixshop") || ns.contains("phoenix_shop")) {
                    return true;
                }
            }
        }
        return false;
    }

    public static String toLocationKey(Location loc) {
        return loc.getWorld().getName() + ";" + loc.getBlockX() + ";" + loc.getBlockY() + ";" + loc.getBlockZ();
    }

    public static @Nullable Location fromLocationKey(@Nullable String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String[] parts = key.split(";");
        if (parts.length != 4) {
            return null;
        }
        World world = Bukkit.getWorld(parts[0]);
        if (world == null) {
            return null;
        }
        try {
            int x = Integer.parseInt(parts[1]);
            int y = Integer.parseInt(parts[2]);
            int z = Integer.parseInt(parts[3]);
            return new Location(world, x, y, z);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static String encodeYamlKey(String rawKey) {
        return rawKey.replace(".", "_DOT_").replace(";", "_");
    }

    private static String decodeYamlKey(String encoded) {
        return encoded;
    }

    public static int computeAllowedExtraSlots(int allowedPages, int physicalInventorySize) {
        int totalUnifiedSlots = Math.max(1, allowedPages) * ChestShopStorageConfig.SLOTS_PER_PAGE;
        return Math.max(0, totalUnifiedSlots - physicalInventorySize);
    }
}
