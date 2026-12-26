package de.Z7534.pluginAddonCore.chestshop.storage;

import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Repraesentiert den persistenten Erweiterungsspeicher und die Metadaten
 * eines einzelnen PhoenixShop-ChestShops.
 * <p>
 * {@code extraSlots} speichert alle Items jenseits der physischen Container-Slots
 * als Sparse-Map ({@code unifiedSlot -> ItemStack}) mit stabilem Unified-Slot-Index
 * (unabhaengig davon, ob der physische Container 27 oder 54 Slots besitzt).
 * Bestehende Legacy-Daten ({@code extraIndex = unifiedSlot - physicalSize}) werden
 * beim ersten Zugriff auf das physische Inventar verlustfrei migriert.
 */
public final class ChestShopRecord {

    private final String signKey;
    private String containerKey;

    private @Nullable UUID ownerUuid;
    private @Nullable String ownerName;
    private int cachedMaxPages;
    private String mode;
    private @Nullable ItemStack shopItem;
    private @Nullable ItemStack paymentItem;
    private boolean adminShop;
    private boolean legacyExtraSlots;

    private final NavigableMap<Integer, ItemStack> extraSlots = new TreeMap<>();

    public ChestShopRecord(String signKey, String containerKey) {
        this.signKey = signKey;
        this.containerKey = containerKey;
        this.cachedMaxPages = 1;
        this.mode = "UNKNOWN";
    }

    public String getSignKey() {
        return signKey;
    }

    public String getContainerKey() {
        return containerKey;
    }

    public void setContainerKey(String containerKey) {
        this.containerKey = containerKey;
    }

    public @Nullable UUID getOwnerUuid() {
        return ownerUuid;
    }

    public void setOwnerUuid(@Nullable UUID ownerUuid) {
        this.ownerUuid = ownerUuid;
    }

    public @Nullable String getOwnerName() {
        return ownerName;
    }

    public void setOwnerName(@Nullable String ownerName) {
        this.ownerName = ownerName;
    }

    public int getCachedMaxPages() {
        return cachedMaxPages;
    }

    public void setCachedMaxPages(int cachedMaxPages) {
        this.cachedMaxPages = Math.max(1, cachedMaxPages);
    }

    public String getMode() {
        return mode;
    }

    public void setMode(@Nullable String mode) {
        if (mode == null || mode.isBlank()) {
            this.mode = "UNKNOWN";
        } else {
            this.mode = mode.trim().toUpperCase(java.util.Locale.ROOT);
        }
    }

    public @Nullable ItemStack getShopItem() {
        return shopItem != null ? shopItem.clone() : null;
    }

    public void setShopItem(@Nullable ItemStack shopItem) {
        if (shopItem == null || shopItem.getType().isAir()) {
            this.shopItem = null;
        } else {
            ItemStack copy = shopItem.clone();
            copy.setAmount(1);
            this.shopItem = copy;
        }
    }

    public @Nullable ItemStack getPaymentItem() {
        return paymentItem != null ? paymentItem.clone() : null;
    }

    public void setPaymentItem(@Nullable ItemStack paymentItem) {
        if (paymentItem == null || paymentItem.getType().isAir()) {
            this.paymentItem = null;
        } else {
            ItemStack copy = paymentItem.clone();
            copy.setAmount(1);
            this.paymentItem = copy;
        }
    }

    public boolean isAdminShop() {
        return adminShop;
    }

    public void setAdminShop(boolean adminShop) {
        this.adminShop = adminShop;
    }

    public boolean isLegacyExtraSlots() {
        return legacyExtraSlots;
    }

    public void setLegacyExtraSlots(boolean legacyExtraSlots) {
        this.legacyExtraSlots = legacyExtraSlots;
    }

    /**
     * Migriert Legacy-Extra-Slots ({@code extraIndex}) einmalig in stabile Unified-Slot-Indizes
     * ({@code physicalSize + extraIndex}) und verschiebt bei einer Kisten-Vergroesserung
     * (z. B. Einzelkiste 27 -> Doppelkiste 54) alle Extra-Slots unterhalb von {@code physicalSize}
     * verlustfrei in die neuen physischen Slots (oder freie Slots >= {@code physicalSize}),
     * sodass sich Slots auf Seite 2..N niemals verschieben.
     *
     * @return {@code true}, wenn Daten migriert oder verschoben wurden
     */
    public boolean migrateAndReconcile(@Nullable Inventory physicalInv) {
        if (physicalInv == null) {
            return false;
        }
        int physicalSize = physicalInv.getSize();
        boolean changed = false;

        if (legacyExtraSlots) {
            if (!extraSlots.isEmpty()) {
                NavigableMap<Integer, ItemStack> migrated = new TreeMap<>();
                for (Map.Entry<Integer, ItemStack> entry : extraSlots.entrySet()) {
                    if (entry.getKey() != null && entry.getKey() >= 0 && entry.getValue() != null
                            && !entry.getValue().getType().isAir() && entry.getValue().getAmount() > 0) {
                        migrated.put(physicalSize + entry.getKey(), entry.getValue());
                    }
                }
                extraSlots.clear();
                extraSlots.putAll(migrated);
            }
            legacyExtraSlots = false;
            changed = true;
        }

        // Falls ein Shop von Einzelkiste (27) zu Doppelkiste (54) erweitert wurde:
        // Extra-Slots im Bereich [0, physicalSize) verlustfrei in die physische Kiste uebernehmen.
        List<Integer> overlappingKeys = new ArrayList<>();
        for (Integer key : extraSlots.keySet()) {
            if (key < physicalSize) {
                overlappingKeys.add(key);
            } else {
                break;
            }
        }
        if (!overlappingKeys.isEmpty()) {
            for (Integer key : overlappingKeys) {
                ItemStack stack = extraSlots.remove(key);
                if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
                    continue;
                }
                changed = true;
                ItemStack existingAtSlot = physicalInv.getItem(key);
                if (existingAtSlot == null || existingAtSlot.getType().isAir()) {
                    physicalInv.setItem(key, stack);
                    continue;
                }
                // Zielslot belegt -> in beliebigen freien physischen Slot legen
                Map<Integer, ItemStack> leftover = physicalInv.addItem(stack);
                for (ItemStack rem : leftover.values()) {
                    if (rem == null || rem.getType().isAir() || rem.getAmount() <= 0) {
                        continue;
                    }
                    int freeIdx = physicalSize;
                    while (extraSlots.containsKey(freeIdx)) {
                        freeIdx++;
                    }
                    extraSlots.put(freeIdx, rem);
                }
            }
        }

        return changed;
    }

    public NavigableMap<Integer, ItemStack> getExtraSlots() {
        return extraSlots;
    }

    public @Nullable ItemStack getExtraSlot(int extraIndex) {
        if (extraIndex < 0) {
            return null;
        }
        ItemStack stack = extraSlots.get(extraIndex);
        if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
            return null;
        }
        return stack;
    }

    public void setExtraSlot(int extraIndex, @Nullable ItemStack item) {
        if (extraIndex < 0) {
            return;
        }
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
            extraSlots.remove(extraIndex);
        } else {
            extraSlots.put(extraIndex, item.clone());
        }
    }

    public boolean hasExtraItems() {
        return !extraSlots.isEmpty();
    }

    public int getTotalExtraItemCount() {
        int sum = 0;
        for (ItemStack stack : extraSlots.values()) {
            if (stack != null && !stack.getType().isAir() && stack.getAmount() > 0) {
                sum += stack.getAmount();
            }
        }
        return sum;
    }

    /**
     * Berechnet die hoechste Seite (1-basiert), die aktuell mindestens ein Item
     * in {@code extraSlots} enthaelt.
     */
    public int getHighestOccupiedPage(int physicalInventorySize) {
        if (extraSlots.isEmpty()) {
            return 1;
        }
        int highestKey = extraSlots.lastKey();
        int unifiedSlot = legacyExtraSlots ? (physicalInventorySize + highestKey) : highestKey;
        return (unifiedSlot / ChestShopStorageConfig.SLOTS_PER_PAGE) + 1;
    }

    /**
     * Entfernt leere/ungueltige Eintraege aus der Sparse-Map.
     */
    public void cleanupEmptyExtraSlots() {
        extraSlots.entrySet().removeIf(entry -> {
            ItemStack value = entry.getValue();
            return entry.getKey() == null
                    || entry.getKey() < 0
                    || value == null
                    || value.getType().isAir()
                    || value.getAmount() <= 0;
        });
    }

    public Map<Integer, ItemStack> copyExtraSlotsSnapshot() {
        NavigableMap<Integer, ItemStack> copy = new TreeMap<>();
        for (Map.Entry<Integer, ItemStack> entry : extraSlots.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().getType().isAir()) {
                copy.put(entry.getKey(), entry.getValue().clone());
            }
        }
        return copy;
    }
}
