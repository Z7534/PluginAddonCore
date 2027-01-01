package de.Z7534.pluginAddonCore.spawner.coreprotect;

import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Berechnet exakte Item-Differenzen im Spielerinventar (Slots 0–35) sowie Konsolidierungen
 * von Item-Listen fuer das SmartSpawner CoreProtect-Logging.
 */
public final class InventoryDiffCalculator {

    private static final int PLAYER_STORAGE_SLOTS = 36;

    private InventoryDiffCalculator() {
    }

    /**
     * Erstellt einen Snapshot aller Items in den 36 Haupt-Inventarslots ({@code 0..35})
     * eines Spielers (exakt der Bereich, in den SmartSpawner Items transferiert).
     */
    public static Map<ItemKey, Long> snapshotPlayerStorage(@Nullable PlayerInventory inventory) {
        if (inventory == null) {
            return Collections.emptyMap();
        }
        Map<ItemKey, Long> counts = new LinkedHashMap<>();
        for (int slot = 0; slot < PLAYER_STORAGE_SLOTS; slot++) {
            ItemStack item = inventory.getItem(slot);
            addItemToMap(counts, item);
        }
        return counts;
    }

    /**
     * Fuegt ein einzelnes {@link ItemStack} einem bestehenden Snapshot hinzu (z. B. bei Item-Pickup).
     */
    public static void addItemToMap(Map<ItemKey, Long> counts, @Nullable ItemStack item) {
        if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
            return;
        }
        ItemKey key = ItemKey.of(item);
        counts.merge(key, (long) item.getAmount(), Long::sum);
    }

    /**
     * Berechnet alle Items, die zwischen {@code before} und {@code after} neu hinzugekommen sind.
     */
    public static List<ItemStack> computePositiveItemDiff(
            Map<ItemKey, Long> before,
            Map<ItemKey, Long> after
    ) {
        Map<ItemKey, Long> diff = computePositiveLongDiff(before, after);
        if (diff.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemStack> result = new ArrayList<>(diff.size());
        for (Map.Entry<ItemKey, Long> entry : diff.entrySet()) {
            long gained = entry.getValue();
            if (gained > 0L) {
                result.add(entry.getKey().createStack(gained));
            }
        }
        return result;
    }

    /**
     * Konsolidiert gleiche Items einer Liste (z. B. aus {@code SpawnerDropAllEvent} oder {@code SpawnerSellEvent})
     * auf jeweils einen einzelnen {@link ItemStack} pro Item-Signatur.
     */
    public static List<ItemStack> consolidateItems(@Nullable Collection<ItemStack> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }
        Map<ItemKey, Long> totals = new LinkedHashMap<>();
        for (ItemStack item : items) {
            addItemToMap(totals, item);
        }
        if (totals.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemStack> consolidated = new ArrayList<>(totals.size());
        for (Map.Entry<ItemKey, Long> entry : totals.entrySet()) {
            if (entry.getValue() > 0L) {
                consolidated.add(entry.getKey().createStack(entry.getValue()));
            }
        }
        return consolidated;
    }

    /**
     * Generische positive Mengen-Differenz ({@code max(0, after - before)}) fuer exaktes Unit-Testing.
     */
    public static <K> Map<K, Long> computePositiveLongDiff(
            Map<K, Long> before,
            Map<K, Long> after
    ) {
        if (after == null || after.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<K, Long> beforeSafe = before != null ? before : Collections.emptyMap();
        Map<K, Long> result = new LinkedHashMap<>();
        for (Map.Entry<K, Long> entry : after.entrySet()) {
            long afterVal = entry.getValue() != null ? entry.getValue() : 0L;
            long beforeVal = beforeSafe.getOrDefault(entry.getKey(), 0L);
            long delta = afterVal - beforeVal;
            if (delta > 0L) {
                result.put(entry.getKey(), delta);
            }
        }
        return result;
    }

    /**
     * Normalisierter Item-Schluessel (Menge = 1), sodass {@code equals}/{@code hashCode}
     * exakt {@link ItemStack#isSimilar(ItemStack)} abbildet inkl. vollstaendiger {@code ItemMeta}.
     */
    public static final class ItemKey {

        private final ItemStack template;

        private ItemKey(ItemStack template) {
            this.template = template;
        }

        public static ItemKey of(ItemStack source) {
            ItemStack single = source.clone();
            single.setAmount(1);
            return new ItemKey(single);
        }

        public ItemStack createStack(long amount) {
            ItemStack stack = template.clone();
            stack.setAmount((int) Math.min(Math.max(1L, amount), Integer.MAX_VALUE));
            return stack;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ItemKey other)) return false;
            return template.isSimilar(other.template);
        }

        @Override
        public int hashCode() {
            return Objects.hashCode(template);
        }
    }
}
