package de.Z7534.pluginAddonCore.spawner.listener;

import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.service.SellMultiplierService;
import github.nighter.smartspawner.api.events.SpawnerSellEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * SmartSpawner-API-Hook fuer {@link SpawnerSellEvent}, der den Verkaufswert
 * mit dem konfigurierten Basis- und Spieler-Permission-Multiplikator skaliert.
 */
public final class SpawnerSellMultiplierListener implements Listener {

    private static final double EPSILON = 1e-9;

    private final SellMultiplierConfig config;
    private final SellMultiplierService multiplierService;

    public SpawnerSellMultiplierListener(
            SellMultiplierConfig config,
            SellMultiplierService multiplierService
    ) {
        this.config = config;
        this.multiplierService = multiplierService;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawnerSell(SpawnerSellEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        Player player = event.getPlayer();
        if (player == null) {
            return;
        }

        double originalAmount = event.getMoneyAmount();
        if (!Double.isFinite(originalAmount) || originalAmount <= 0.0) {
            return;
        }

        double multiplier = multiplierService.resolveEffectiveMultiplier(player);
        if (Math.abs(multiplier - 1.0) < EPSILON) {
            return;
        }

        double finalAmount = multiplierService.calculateFinalAmount(originalAmount, multiplier);
        event.setMoneyAmount(finalAmount);

        if (config.isNotifyPlayer()) {
            player.sendMessage(config.formatMultiplierApplied(multiplier, originalAmount, finalAmount));
        }
    }
}
