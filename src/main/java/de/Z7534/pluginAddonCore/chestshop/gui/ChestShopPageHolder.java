package de.Z7534.pluginAddonCore.chestshop.gui;

import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * Eindeutiger {@link InventoryHolder} fuer ein geoeffnetes Multi-Page ChestShop-Lager-GUI.
 */
public final class ChestShopPageHolder implements InventoryHolder {

    private final ChestShopPageGuiManager.ActiveGuiSession session;
    private Inventory inventory;

    public ChestShopPageHolder(ChestShopPageGuiManager.ActiveGuiSession session) {
        this.session = session;
    }

    public ChestShopPageGuiManager.ActiveGuiSession getSession() {
        return session;
    }

    void setInventory(Inventory inventory) {
        this.inventory = inventory;
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
