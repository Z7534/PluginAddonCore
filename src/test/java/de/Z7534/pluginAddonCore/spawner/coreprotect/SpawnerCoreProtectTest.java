package de.Z7534.pluginAddonCore.spawner.coreprotect;

import org.bukkit.Location;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpawnerCoreProtectTest {

    @Test
    void positiveDiffReturnsExactGainedAmountWhenStackingWithExistingItems() {
        Map<String, Long> before = Map.of("IRON_INGOT", 60L, "POPPY", 12L);
        Map<String, Long> after = Map.of("IRON_INGOT", 124L, "POPPY", 12L);

        Map<String, Long> diff = InventoryDiffCalculator.computePositiveLongDiff(before, after);

        assertEquals(Map.of("IRON_INGOT", 64L), diff);
    }

    @Test
    void positiveDiffHandlesNewItemAndPartialTakeAll() {
        Map<String, Long> before = Map.of("ROTTEN_FLESH", 10L);
        Map<String, Long> after = new LinkedHashMap<>();
        after.put("ROTTEN_FLESH", 27L); // nur 17 passten ins Inventar
        after.put("IRON_INGOT", 128L);  // komplett neu hinzugekommen

        Map<String, Long> diff = InventoryDiffCalculator.computePositiveLongDiff(before, after);

        assertEquals(2, diff.size());
        assertEquals(17L, diff.get("ROTTEN_FLESH"));
        assertEquals(128L, diff.get("IRON_INGOT"));
    }

    @Test
    void positiveDiffIgnoresDecreasedOrUnchangedCounts() {
        Map<String, Long> before = Map.of("BONE", 64L, "ARROW", 32L);
        Map<String, Long> after = Map.of("BONE", 32L, "ARROW", 32L);

        Map<String, Long> diff = InventoryDiffCalculator.computePositiveLongDiff(before, after);

        assertTrue(diff.isEmpty());
    }

    @Test
    void positiveDiffHandlesNullAndEmptySnapshotsSafely() {
        assertTrue(InventoryDiffCalculator.computePositiveLongDiff(null, Collections.emptyMap()).isEmpty());
        assertTrue(InventoryDiffCalculator.computePositiveLongDiff(Map.of("A", 5L), null).isEmpty());
        assertEquals(
                Map.of("GOLD_INGOT", 500L),
                InventoryDiffCalculator.computePositiveLongDiff(null, Map.of("GOLD_INGOT", 500L))
        );
    }

    @Test
    void configRespectsAllToggleFlags() {
        SpawnerCoreProtectConfig cfg = new SpawnerCoreProtectConfig(
                true, false, true, true, false, true, false, true, true, false, true
        );
        assertTrue(cfg.isEnabled());
        assertFalse(cfg.isEnableInspectorRightClick());
        assertTrue(cfg.isLogPlaceAndStack());
        assertTrue(cfg.isLogBreakAndRemove());
        assertFalse(cfg.isLogExplosions());
        assertTrue(cfg.isLogStorageClicks());
        assertFalse(cfg.isLogTakeAll());
        assertTrue(cfg.isLogDropAll());
        assertTrue(cfg.isLogSellAll());
        assertFalse(cfg.isLogBreakLostItems());
        assertTrue(cfg.isLogInteractions());
    }

    @Test
    void resolveExplosionActorFallsBackToExplosionWhenNull() {
        assertEquals("#explosion", SpawnerCoreProtectListener.resolveExplosionActor(null));
    }

    @Test
    void blockKeyNormalizesDoubleCoordinatesToBlockCoordinates() {
        Location loc = new Location(null, 12.9, 64.2, -5.1);
        assertEquals("unknown:12:64:-6", SpawnerCoreProtectListener.blockKey(loc));
    }

    @Test
    void reflectionBridgeHandlesNullHoldersSafely() {
        assertFalse(SmartSpawnerReflectionBridge.isStoragePageHolder(null));
        assertFalse(SmartSpawnerReflectionBridge.isAnySmartSpawnerGui(null));
        assertFalse(SmartSpawnerReflectionBridge.isSmartSpawnerLocation(null));
        assertTrue(SmartSpawnerReflectionBridge.snapshotVirtualInventory(null).isEmpty());
    }

    @Test
    void formatsMobSpawnerAndItemSpawnerTooltipsCleanly() {
        assertEquals(
                "Iron Golem Spawner",
                SmartSpawnerReflectionBridge.formatSpawnerDisplayNameFromNames("IRON_GOLEM", null)
        );
        assertEquals(
                "iron_golem_spawner",
                SmartSpawnerReflectionBridge.formatSpawnerTypeKeyFromNames("IRON_GOLEM", null)
        );

        assertEquals(
                "Diamond Item Spawner",
                SmartSpawnerReflectionBridge.formatSpawnerDisplayNameFromNames("ITEM", "DIAMOND")
        );
        assertEquals(
                "diamond_item_spawner",
                SmartSpawnerReflectionBridge.formatSpawnerTypeKeyFromNames("ITEM", "DIAMOND")
        );

        assertEquals(
                "SmartSpawner",
                SmartSpawnerReflectionBridge.formatSpawnerDisplayNameFromNames(null, null)
        );
        assertEquals(
                "spawner",
                SmartSpawnerReflectionBridge.formatSpawnerTypeKeyFromNames("UNKNOWN", null)
        );
    }
}
