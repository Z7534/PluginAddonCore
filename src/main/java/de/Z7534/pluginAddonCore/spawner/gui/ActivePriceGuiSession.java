package de.Z7534.pluginAddonCore.spawner.gui;

import org.bukkit.inventory.Inventory;
import org.jetbrains.annotations.Nullable;

/**
 * Thread-sichere Sitzung fuer ein aktuell geoeffnetes SmartSpawner-GUI,
 * dessen angezeigter Verkaufswert live mit dem Spieler-Multiplikator aktualisiert wird.
 */
public final class ActivePriceGuiSession {

    private final Inventory trackedInventory;
    private final @Nullable Object spawnerData;
    private final int topInventorySize;

    private volatile double multiplier;
    private volatile int containerId = -1;

    public ActivePriceGuiSession(
            Inventory trackedInventory,
            @Nullable Object spawnerData,
            int topInventorySize,
            double multiplier
    ) {
        this.trackedInventory = trackedInventory;
        this.spawnerData = spawnerData;
        this.topInventorySize = topInventorySize;
        this.multiplier = multiplier;
    }

    public Inventory getTrackedInventory() {
        return trackedInventory;
    }

    public @Nullable Object getSpawnerData() {
        return spawnerData;
    }

    public int getTopInventorySize() {
        return topInventorySize;
    }

    public double getMultiplier() {
        return multiplier;
    }

    public void setMultiplier(double multiplier) {
        this.multiplier = multiplier;
    }

    public int getContainerId() {
        return containerId;
    }

    public void setContainerId(int containerId) {
        this.containerId = containerId;
    }

    public boolean matchesContainerId(int packetContainerId) {
        if (packetContainerId <= 0) {
            return false;
        }
        int known = this.containerId;
        return known == -1 || known == packetContainerId;
    }
}
