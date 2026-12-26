package de.Z7534.pluginAddonCore.chestshop.storage;

import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopPageService;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Synchronisiert Items verlust- und dupe-frei zwischen dem physischen Container
 * (den PhoenixShop fuer Trades prueft) und den virtuellen Erweiterungsseiten ({@code extraSlots}).
 * <ul>
 *     <li>{@code BUY}: Zieht Shop-Items automatisch aus den Zusatzseiten in die physische Kiste nach.</li>
 *     <li>{@code SELL}: Verschiebt ueberschuessige Items aus der physischen Kiste in freie Zusatzseiten-Slots.</li>
 *     <li>{@code BOTH}: Haelt einen konfigurierbaren Anteil der physischen Kiste befuellt und den Rest frei.</li>
 * </ul>
 */
public final class ChestShopBufferSynchronizer {

    private final ChestShopStorageConfig config;
    private final ChestShopPageService pageService;

    public ChestShopBufferSynchronizer(ChestShopStorageConfig config, ChestShopPageService pageService) {
        this.config = config;
        this.pageService = pageService;
    }

    /**
     * Balanciert das physische Inventar und {@code record.getExtraSlots()} gemaess dem Shop-Modus.
     *
     * @return {@code true}, wenn mindestens ein Item verschoben wurde
     */
    public boolean rebalance(ChestShopRecord record, @Nullable Inventory physicalInv) {
        if (record == null || physicalInv == null || record.isAdminShop()) {
            return false;
        }

        record.cleanupEmptyExtraSlots();

        boolean changed = record.migrateAndReconcile(physicalInv);

        int physicalSize = physicalInv.getSize();
        int allowedPages = pageService.resolveAllowedPagesForShop(record);
        int maxAllowedUnifiedSlots = Math.max(1, allowedPages) * ChestShopStorageConfig.SLOTS_PER_PAGE;
        boolean hasExtraCapacity = maxAllowedUnifiedSlots > physicalSize;

        String mode = record.getMode();
        ItemStack shopItem = record.getShopItem();
        ItemStack paymentItem = record.getPaymentItem();

        switch (mode) {
            case "SELL" -> {
                // Fuer Verkaufs-Shops: Physische Kiste moeglichst freihalten, damit Spieler verkaufen koennen
                if (hasExtraCapacity) {
                    changed |= pushAllToExtra(record, physicalInv, physicalSize, maxAllowedUnifiedSlots, null, 0);
                }
            }
            case "BOTH" -> {
                int targetStockSlots = Math.max(1, (int) Math.round(physicalSize * config.getBothModeStockRatio()));
                int desiredFreeSlots = Math.max(1, physicalSize - targetStockSlots);

                // 1. Falls Zahlung in Items erfolgt, Zahlungs-Items zuerst in Extra-Seiten auslagern
                if (paymentItem != null && hasExtraCapacity) {
                    changed |= pushMatchingToExtra(record, physicalInv, physicalSize, maxAllowedUnifiedSlots, paymentItem, 0);
                }

                // 2. Falls zu wenige freie Slots fuer Verkaeufe da sind -> Ueberschuss auslagern
                int freeSlots = countEmptySlots(physicalInv);
                if (freeSlots < desiredFreeSlots && hasExtraCapacity) {
                    int slotsToFree = desiredFreeSlots - freeSlots;
                    changed |= pushExcessToExtra(record, physicalInv, physicalSize, maxAllowedUnifiedSlots, slotsToFree);
                }

                // 3. Falls zu wenig Ware fuer Kaeufe da ist -> Ware aus Extra-Seiten nachziehen
                int currentStockSlots = countMatchingOrOccupiedSlots(physicalInv, shopItem);
                if (currentStockSlots < targetStockSlots && record.hasExtraItems()) {
                    int maxPhysicalFilled = physicalSize - desiredFreeSlots;
                    changed |= pullFromExtraToPhysical(record, physicalInv, shopItem, maxPhysicalFilled);
                }
            }
            case "BUY" -> {
                int keepFreeSlots = 0;
                if (paymentItem != null && hasExtraCapacity) {
                    keepFreeSlots = Math.max(2, (int) Math.round(physicalSize * config.getItemPaymentFreeRatio()));
                    // Bezahl-Items in Extra-Seiten verschieben, damit Platz fuer neue Bezahlungen bleibt
                    changed |= pushMatchingToExtra(record, physicalInv, physicalSize, maxAllowedUnifiedSlots, paymentItem, 0);
                }

                // Falls benoetigter Freiraum fuer Item-Zahlungen fehlt -> Platz schaffen
                if (keepFreeSlots > 0 && hasExtraCapacity) {
                    int freeSlots = countEmptySlots(physicalInv);
                    if (freeSlots < keepFreeSlots) {
                        changed |= pushExcessToExtra(record, physicalInv, physicalSize, maxAllowedUnifiedSlots, keepFreeSlots - freeSlots);
                    }
                }

                // Shop-Items aus Extra-Seiten in die physische Kiste nachziehen
                if (record.hasExtraItems()) {
                    int maxPhysicalFilled = physicalSize - keepFreeSlots;
                    changed |= pullFromExtraToPhysical(record, physicalInv, shopItem, maxPhysicalFilled);
                }
            }
            default -> {
                // UNKNOWN (z. B. neu erstellter/bestehender Shop vor dem ersten Trade):
                // Ziehe nur nach, falls die physische Kiste leer ist und Extra-Seiten Items haben.
                if (isEmpty(physicalInv) && record.hasExtraItems()) {
                    changed |= pullFromExtraToPhysical(record, physicalInv, shopItem, physicalSize);
                }
            }
        }

        if (changed) {
            record.cleanupEmptyExtraSlots();
        }
        return changed;
    }

    /**
     * Zieht Items (bevorzugt {@code filterItem}, falls bekannt) aus {@code record.extraSlots}
     * in freie/unvollstaendige Slots von {@code physicalInv}, ohne {@code maxOccupiedPhysicalSlots}
     * zu ueberschreiten.
     */
    private static boolean pullFromExtraToPhysical(
            ChestShopRecord record,
            Inventory physicalInv,
            @Nullable ItemStack filterItem,
            int maxOccupiedPhysicalSlots
    ) {
        boolean changed = false;
        List<Integer> extraKeys = new ArrayList<>(record.getExtraSlots().keySet());

        for (Integer extraIdx : extraKeys) {
            ItemStack extraStack = record.getExtraSlot(extraIdx);
            if (extraStack == null) {
                continue;
            }
            if (filterItem != null && !extraStack.isSimilar(filterItem)) {
                continue;
            }

            ItemStack remaining = insertIntoPhysicalInventory(physicalInv, extraStack.clone(), maxOccupiedPhysicalSlots);
            if (remaining == null || remaining.getAmount() != extraStack.getAmount()) {
                record.setExtraSlot(extraIdx, remaining);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Verschiebt alle (oder nur passende) Items aus {@code physicalInv} in freie/unvollstaendige
     * Slots von {@code record.extraSlots} innerhalb von {@code [minExtraSlot, maxAllowedUnifiedSlots)}.
     */
    private static boolean pushAllToExtra(
            ChestShopRecord record,
            Inventory physicalInv,
            int minExtraSlot,
            int maxAllowedUnifiedSlots,
            @Nullable ItemStack onlyMatching,
            int keepPhysicalSlots
    ) {
        boolean changed = false;
        int size = physicalInv.getSize();
        int occupied = countOccupiedSlots(physicalInv);

        for (int slot = size - 1; slot >= 0 && occupied > keepPhysicalSlots; slot--) {
            ItemStack stack = physicalInv.getItem(slot);
            if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
                continue;
            }
            if (onlyMatching != null && !stack.isSimilar(onlyMatching)) {
                continue;
            }

            ItemStack remaining = insertIntoExtraSlots(record, stack.clone(), minExtraSlot, maxAllowedUnifiedSlots);
            if (remaining == null || remaining.getAmount() != stack.getAmount()) {
                physicalInv.setItem(slot, remaining);
                changed = true;
                if (remaining == null || remaining.getType().isAir()) {
                    occupied--;
                }
            }
        }
        return changed;
    }

    private static boolean pushMatchingToExtra(
            ChestShopRecord record,
            Inventory physicalInv,
            int minExtraSlot,
            int maxAllowedUnifiedSlots,
            ItemStack matchingItem,
            int keepPhysicalSlots
    ) {
        return pushAllToExtra(record, physicalInv, minExtraSlot, maxAllowedUnifiedSlots, matchingItem, keepPhysicalSlots);
    }

    private static boolean pushExcessToExtra(
            ChestShopRecord record,
            Inventory physicalInv,
            int minExtraSlot,
            int maxAllowedUnifiedSlots,
            int slotsToFree
    ) {
        if (slotsToFree <= 0) {
            return false;
        }
        boolean changed = false;
        int freed = 0;

        for (int slot = physicalInv.getSize() - 1; slot >= 0 && freed < slotsToFree; slot--) {
            ItemStack stack = physicalInv.getItem(slot);
            if (stack == null || stack.getType().isAir() || stack.getAmount() <= 0) {
                continue;
            }

            ItemStack remaining = insertIntoExtraSlots(record, stack.clone(), minExtraSlot, maxAllowedUnifiedSlots);
            if (remaining == null || remaining.getAmount() != stack.getAmount()) {
                physicalInv.setItem(slot, remaining);
                changed = true;
                if (remaining == null || remaining.getType().isAir()) {
                    freed++;
                }
            }
        }
        return changed;
    }

    private static @Nullable ItemStack insertIntoPhysicalInventory(
            Inventory physicalInv,
            ItemStack toInsert,
            int maxOccupiedSlots
    ) {
        int maxStack = Math.max(1, toInsert.getMaxStackSize());
        int remainingAmount = toInsert.getAmount();
        int size = physicalInv.getSize();

        // 1. Zuerst bestehende unvollstaendige Stacks auffuellen (verbraucht keine neuen Slots)
        for (int i = 0; i < size && remainingAmount > 0; i++) {
            ItemStack existing = physicalInv.getItem(i);
            if (existing == null || existing.getType().isAir()) {
                continue;
            }
            if (existing.isSimilar(toInsert) && existing.getAmount() < maxStack) {
                int canAdd = Math.min(remainingAmount, maxStack - existing.getAmount());
                ItemStack updated = existing.clone();
                updated.setAmount(existing.getAmount() + canAdd);
                physicalInv.setItem(i, updated);
                remainingAmount -= canAdd;
            }
        }

        // 2. Danach freie Slots befuellen, solange maxOccupiedSlots eingehalten wird
        if (remainingAmount > 0) {
            int occupied = countOccupiedSlots(physicalInv);
            for (int i = 0; i < size && remainingAmount > 0 && occupied < maxOccupiedSlots; i++) {
                ItemStack existing = physicalInv.getItem(i);
                if (existing == null || existing.getType().isAir()) {
                    int place = Math.min(remainingAmount, maxStack);
                    ItemStack placed = toInsert.clone();
                    placed.setAmount(place);
                    physicalInv.setItem(i, placed);
                    remainingAmount -= place;
                    occupied++;
                }
            }
        }

        if (remainingAmount <= 0) {
            return null;
        }
        ItemStack leftover = toInsert.clone();
        leftover.setAmount(remainingAmount);
        return leftover;
    }

    private static @Nullable ItemStack insertIntoExtraSlots(
            ChestShopRecord record,
            ItemStack toInsert,
            int minExtraSlot,
            int maxAllowedUnifiedSlots
    ) {
        int maxStack = Math.max(1, toInsert.getMaxStackSize());
        int remainingAmount = toInsert.getAmount();

        // 1. Bestehende unvollstaendige Stacks in erlaubten Extra-Slots auffuellen
        for (Map.Entry<Integer, ItemStack> entry : record.getExtraSlots().entrySet()) {
            int idx = entry.getKey();
            if (idx < minExtraSlot || idx >= maxAllowedUnifiedSlots) {
                continue;
            }
            ItemStack existing = entry.getValue();
            if (existing == null || existing.getType().isAir()) {
                continue;
            }
            if (existing.isSimilar(toInsert) && existing.getAmount() < maxStack && remainingAmount > 0) {
                int canAdd = Math.min(remainingAmount, maxStack - existing.getAmount());
                ItemStack updated = existing.clone();
                updated.setAmount(existing.getAmount() + canAdd);
                record.setExtraSlot(idx, updated);
                remainingAmount -= canAdd;
            }
            if (remainingAmount <= 0) {
                break;
            }
        }

        // 2. Freie Extra-Slots im erlaubten Bereich belegen
        for (int idx = minExtraSlot; idx < maxAllowedUnifiedSlots && remainingAmount > 0; idx++) {
            if (record.getExtraSlot(idx) == null) {
                int place = Math.min(remainingAmount, maxStack);
                ItemStack placed = toInsert.clone();
                placed.setAmount(place);
                record.setExtraSlot(idx, placed);
                remainingAmount -= place;
            }
        }

        if (remainingAmount <= 0) {
            return null;
        }
        ItemStack leftover = toInsert.clone();
        leftover.setAmount(remainingAmount);
        return leftover;
    }

    private static boolean isEmpty(Inventory inv) {
        return countOccupiedSlots(inv) == 0;
    }

    private static int countEmptySlots(Inventory inv) {
        return inv.getSize() - countOccupiedSlots(inv);
    }

    private static int countOccupiedSlots(Inventory inv) {
        int count = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item != null && !item.getType().isAir() && item.getAmount() > 0) {
                count++;
            }
        }
        return count;
    }

    private static int countMatchingOrOccupiedSlots(Inventory inv, @Nullable ItemStack filter) {
        int count = 0;
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack item = inv.getItem(i);
            if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
                continue;
            }
            if (filter == null || item.isSimilar(filter)) {
                count++;
            }
        }
        return count;
    }
}
