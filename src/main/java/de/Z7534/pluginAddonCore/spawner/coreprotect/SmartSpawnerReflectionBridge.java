package de.Z7534.pluginAddonCore.spawner.coreprotect;

import github.nighter.smartspawner.api.SmartSpawnerAPI;
import github.nighter.smartspawner.api.SmartSpawnerProvider;
import github.nighter.smartspawner.api.data.SpawnerDataDTO;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gecachte Reflection-Bruecke zu SmartSpawners internen {@code StoragePageHolder}-,
 * {@code SpawnerMenuHolder}- und {@code SpawnerData}-Klassen fuer das CoreProtect-Logging.
 */
public final class SmartSpawnerReflectionBridge {

    static final String MAIN_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.main.SpawnerMenuHolder";
    static final String STORAGE_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.storage.StoragePageHolder";
    static final String SELL_CONFIRM_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.sell.SpawnerSellConfirmHolder";
    static final String FILTER_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.storage.filter.FilterConfigHolder";

    private static volatile boolean holderMethodsInit = false;
    private static volatile Method storageGetSpawnerData;
    private static volatile Method mainGetSpawnerData;

    private static volatile boolean spawnerDataMethodsInit = false;
    private static volatile Method spawnerGetLocation;
    private static volatile Method spawnerGetVirtualInventory;
    private static volatile Method spawnerGetStackSize;
    private static volatile Method spawnerIsSelling;
    private static volatile Method virtualInvGetConsolidatedItems;
    private static volatile Method itemSignatureGetTemplate;

    private static volatile boolean managerInit = false;
    private static volatile Object spawnerManagerInstance;
    private static volatile Method managerGetSpawnerByLocation;

    private SmartSpawnerReflectionBridge() {
    }

    public static boolean isStoragePageHolder(@Nullable InventoryHolder holder) {
        return holder != null && STORAGE_HOLDER_CLASS.equals(holder.getClass().getName());
    }

    public static boolean isAnySmartSpawnerGui(@Nullable InventoryHolder holder) {
        if (holder == null) {
            return false;
        }
        String name = holder.getClass().getName();
        return MAIN_HOLDER_CLASS.equals(name)
                || STORAGE_HOLDER_CLASS.equals(name)
                || SELL_CONFIRM_HOLDER_CLASS.equals(name)
                || FILTER_HOLDER_CLASS.equals(name);
    }

    public static @Nullable Object extractSpawnerData(@Nullable InventoryHolder holder) {
        if (holder == null) {
            return null;
        }
        String name = holder.getClass().getName();
        if (!STORAGE_HOLDER_CLASS.equals(name) && !MAIN_HOLDER_CLASS.equals(name)) {
            return null;
        }
        ensureHolderMethods(holder.getClass().getClassLoader());
        try {
            Method getter = STORAGE_HOLDER_CLASS.equals(name) ? storageGetSpawnerData : mainGetSpawnerData;
            return getter != null ? getter.invoke(holder) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static @Nullable Object getSpawnerDataByLocation(@Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        ensureManager();
        Object mgr = spawnerManagerInstance;
        Method method = managerGetSpawnerByLocation;
        if (mgr == null || method == null) {
            return null;
        }
        try {
            return method.invoke(mgr, location);
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static @Nullable Location getSpawnerLocation(@Nullable Object spawnerData) {
        if (spawnerData == null) {
            return null;
        }
        ensureSpawnerDataMethods(spawnerData.getClass());
        Method method = spawnerGetLocation;
        if (method == null) {
            return null;
        }
        try {
            Object val = method.invoke(spawnerData);
            return val instanceof Location loc ? loc : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static int getStackSize(@Nullable Object spawnerData) {
        if (spawnerData == null) {
            return -1;
        }
        ensureSpawnerDataMethods(spawnerData.getClass());
        Method method = spawnerGetStackSize;
        if (method == null) {
            return -1;
        }
        try {
            Object val = method.invoke(spawnerData);
            return val instanceof Number n ? n.intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    public static boolean isSelling(@Nullable Object spawnerData) {
        if (spawnerData == null) {
            return false;
        }
        ensureSpawnerDataMethods(spawnerData.getClass());
        Method method = spawnerIsSelling;
        if (method == null) {
            return false;
        }
        try {
            Object val = method.invoke(spawnerData);
            return Boolean.TRUE.equals(val);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Erstellt einen konsolidierten Snapshot aller aktuell im {@code VirtualInventory}
     * gelagerten Items eines SmartSpawners.
     */
    public static List<ItemStack> snapshotVirtualInventory(@Nullable Object spawnerData) {
        if (spawnerData == null) {
            return Collections.emptyList();
        }
        ensureSpawnerDataMethods(spawnerData.getClass());
        Method getVirtualInv = spawnerGetVirtualInventory;
        if (getVirtualInv == null) {
            return Collections.emptyList();
        }
        try {
            Object virtualInv = getVirtualInv.invoke(spawnerData);
            if (virtualInv == null) {
                return Collections.emptyList();
            }
            Method getConsolidated = virtualInvGetConsolidatedItems;
            if (getConsolidated == null) {
                getConsolidated = virtualInv.getClass().getMethod("getConsolidatedItems");
                virtualInvGetConsolidatedItems = getConsolidated;
            }
            Object rawMap = getConsolidated.invoke(virtualInv);
            if (!(rawMap instanceof Map<?, ?> map) || map.isEmpty()) {
                return Collections.emptyList();
            }

            List<ItemStack> result = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Object signature = entry.getKey();
                Object amountObj = entry.getValue();
                if (signature == null || !(amountObj instanceof Number amountNum)) {
                    continue;
                }
                long amount = amountNum.longValue();
                if (amount <= 0L) {
                    continue;
                }
                Method getTemplate = itemSignatureGetTemplate;
                if (getTemplate == null) {
                    getTemplate = signature.getClass().getMethod("getTemplate");
                    itemSignatureGetTemplate = getTemplate;
                }
                Object templateObj = getTemplate.invoke(signature);
                if (templateObj instanceof ItemStack template && !template.getType().isAir()) {
                    ItemStack clone = template.clone();
                    clone.setAmount((int) Math.min(amount, Integer.MAX_VALUE));
                    result.add(clone);
                }
            }
            return result;
        } catch (Throwable ignored) {
            return Collections.emptyList();
        }
    }

    public static @Nullable SpawnerDataDTO getSpawnerDto(@Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return null;
        }
        try {
            SmartSpawnerAPI api = SmartSpawnerProvider.getAPI();
            return api != null ? api.getSpawnerByLocation(location) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isSmartSpawnerLocation(@Nullable Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        if (getSpawnerDto(location) != null) {
            return true;
        }
        return getSpawnerDataByLocation(location) != null;
    }

    /**
     * Erstellt ein repraesentatives Spawner-{@link ItemStack} mit {@code EntityType}-Metadata,
     * {@code DisplayName} (z. B. {@code Iron Golem Spawner}) und {@code Lore} (z. B. {@code iron_golem_spawner})
     * fuer CoreProtect Container-Logs, sodass der genaue Spawner-Typ im Hover-Tooltip von {@code /co i}
     * und {@code /co l} sofort sichtbar ist.
     */
    public static ItemStack createSpawnerLogItem(@Nullable EntityType entityType, int amount) {
        return createSpawnerLogItem(entityType, null, amount);
    }

    public static ItemStack createSpawnerLogItem(
            @Nullable EntityType entityType,
            @Nullable Material itemSpawnerMaterial,
            int amount
    ) {
        int safeAmount = Math.max(1, amount);
        ItemStack stack = new ItemStack(Material.SPAWNER, safeAmount);
        try {
            ItemMeta meta = stack.getItemMeta();
            if (meta != null) {
                if (entityType != null && entityType != EntityType.UNKNOWN
                        && meta instanceof BlockStateMeta blockStateMeta
                        && blockStateMeta.getBlockState() instanceof CreatureSpawner cs) {
                    cs.setSpawnedType(entityType);
                    blockStateMeta.setBlockState(cs);
                }

                String displayName = formatSpawnerDisplayName(entityType, itemSpawnerMaterial);
                String typeKey = formatSpawnerTypeKey(entityType, itemSpawnerMaterial);
                meta.displayName(Component.text(displayName).decoration(TextDecoration.ITALIC, false));
                meta.lore(List.of(Component.text(typeKey).decoration(TextDecoration.ITALIC, false)));
                stack.setItemMeta(meta);
            }
        } catch (Throwable ignored) {
            // Fallback: reiner SPAWNER-Stack ohne ItemMeta
        }
        return stack;
    }

    /**
     * Liest das gespawnte Item-Material eines SmartSpawner Item-Spawners aus dem PDC des Items in der Hand.
     */
    public static @Nullable Material extractItemSpawnerMaterial(@Nullable ItemStack item) {
        if (item == null || item.getType() != Material.SPAWNER || !item.hasItemMeta()) {
            return null;
        }
        try {
            Plugin smartSpawner = Bukkit.getPluginManager().getPlugin("SmartSpawner");
            if (smartSpawner == null) {
                return null;
            }
            ItemMeta meta = item.getItemMeta();
            if (meta == null) {
                return null;
            }
            NamespacedKey key = new NamespacedKey(smartSpawner, "item_spawner_material");
            String materialName = meta.getPersistentDataContainer().get(key, PersistentDataType.STRING);
            if (materialName == null || materialName.isBlank()) {
                return null;
            }
            return Material.matchMaterial(materialName);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Formatiert einen lesbaren Spawner-Anzeigenamen fuer CoreProtect Hover-Tooltips
     * (z. B. {@code Iron Golem Spawner} oder {@code Diamond Item Spawner}).
     */
    public static String formatSpawnerDisplayName(
            @Nullable EntityType entityType,
            @Nullable Material itemSpawnerMaterial
    ) {
        String matName = (itemSpawnerMaterial != null && !itemSpawnerMaterial.isAir())
                ? itemSpawnerMaterial.name()
                : null;
        String entName = (entityType != null && entityType != EntityType.UNKNOWN)
                ? entityType.name()
                : null;
        return formatSpawnerDisplayNameFromNames(entName, matName);
    }

    static String formatSpawnerDisplayNameFromNames(
            @Nullable String entityTypeName,
            @Nullable String itemMaterialName
    ) {
        if (itemMaterialName != null && !itemMaterialName.isBlank()) {
            return toTitleCase(itemMaterialName) + " Item Spawner";
        }
        if (entityTypeName != null && !entityTypeName.isBlank() && !"UNKNOWN".equalsIgnoreCase(entityTypeName)) {
            return toTitleCase(entityTypeName) + " Spawner";
        }
        return "SmartSpawner";
    }

    /**
     * Formatiert den eindeutigen Spawner-Typ-Schluessel fuer die CoreProtect-Tooltip-Lore
     * (z. B. {@code iron_golem_spawner} oder {@code diamond_item_spawner}).
     */
    public static String formatSpawnerTypeKey(
            @Nullable EntityType entityType,
            @Nullable Material itemSpawnerMaterial
    ) {
        String matName = (itemSpawnerMaterial != null && !itemSpawnerMaterial.isAir())
                ? itemSpawnerMaterial.name()
                : null;
        String entName = (entityType != null && entityType != EntityType.UNKNOWN)
                ? entityType.name()
                : null;
        return formatSpawnerTypeKeyFromNames(entName, matName);
    }

    static String formatSpawnerTypeKeyFromNames(
            @Nullable String entityTypeName,
            @Nullable String itemMaterialName
    ) {
        if (itemMaterialName != null && !itemMaterialName.isBlank()) {
            return itemMaterialName.toLowerCase(Locale.ROOT) + "_item_spawner";
        }
        if (entityTypeName != null && !entityTypeName.isBlank() && !"UNKNOWN".equalsIgnoreCase(entityTypeName)) {
            return entityTypeName.toLowerCase(Locale.ROOT) + "_spawner";
        }
        return "spawner";
    }

    private static String toTitleCase(String enumName) {
        String[] parts = enumName.toLowerCase(Locale.ROOT).split("_");
        StringBuilder sb = new StringBuilder(enumName.length());
        for (String part : parts) {
            if (part.isEmpty()) {
                continue;
            }
            if (!sb.isEmpty()) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(part.charAt(0)));
            if (part.length() > 1) {
                sb.append(part.substring(1));
            }
        }
        return sb.toString();
    }

    private static void ensureHolderMethods(ClassLoader classLoader) {
        if (holderMethodsInit) {
            return;
        }
        synchronized (SmartSpawnerReflectionBridge.class) {
            if (holderMethodsInit) {
                return;
            }
            try {
                Class<?> storageCls = Class.forName(STORAGE_HOLDER_CLASS, false, classLoader);
                storageGetSpawnerData = storageCls.getMethod("getSpawnerData");
            } catch (Throwable ignored) {
            }
            try {
                Class<?> mainCls = Class.forName(MAIN_HOLDER_CLASS, false, classLoader);
                mainGetSpawnerData = mainCls.getMethod("getSpawnerData");
            } catch (Throwable ignored) {
            } finally {
                holderMethodsInit = true;
            }
        }
    }

    private static void ensureSpawnerDataMethods(Class<?> spawnerDataClass) {
        if (spawnerDataMethodsInit) {
            return;
        }
        synchronized (SmartSpawnerReflectionBridge.class) {
            if (spawnerDataMethodsInit) {
                return;
            }
            try {
                spawnerGetLocation = spawnerDataClass.getMethod("getSpawnerLocation");
            } catch (Throwable ignored) {
            }
            try {
                spawnerGetVirtualInventory = spawnerDataClass.getMethod("getVirtualInventory");
            } catch (Throwable ignored) {
            }
            try {
                spawnerGetStackSize = spawnerDataClass.getMethod("getStackSize");
            } catch (Throwable ignored) {
            }
            try {
                spawnerIsSelling = spawnerDataClass.getMethod("isSelling");
            } catch (Throwable ignored) {
            } finally {
                spawnerDataMethodsInit = true;
            }
        }
    }

    private static void ensureManager() {
        if (managerInit) {
            return;
        }
        synchronized (SmartSpawnerReflectionBridge.class) {
            if (managerInit) {
                return;
            }
            try {
                Plugin smartSpawner = Bukkit.getPluginManager().getPlugin("SmartSpawner");
                if (smartSpawner != null) {
                    Method getMgr = smartSpawner.getClass().getMethod("getSpawnerManager");
                    Object mgr = getMgr.invoke(smartSpawner);
                    if (mgr != null) {
                        managerGetSpawnerByLocation = mgr.getClass().getMethod("getSpawnerByLocation", Location.class);
                        spawnerManagerInstance = mgr;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                managerInit = true;
            }
        }
    }
}
