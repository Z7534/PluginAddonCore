package de.Z7534.pluginAddonCore.spawner.listener;

import de.Z7534.pluginAddonCore.spawner.config.StackLimitConfig;
import de.Z7534.pluginAddonCore.spawner.service.StackLimitService;
import github.nighter.smartspawner.api.SmartSpawnerAPI;
import github.nighter.smartspawner.api.SmartSpawnerProvider;
import github.nighter.smartspawner.api.data.SpawnerDataDTO;
import github.nighter.smartspawner.api.events.SpawnerPlaceEvent;
import github.nighter.smartspawner.api.events.SpawnerStackEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Primaerer SmartSpawner-API-Hook sowie sekundaerer Interaktions- und Platzierungsschutz
 * zur Durchsetzung spielerindividueller Spawner-Stapellimits.
 */
public final class SpawnerStackLimitListener implements Listener {

    private final StackLimitConfig config;
    private final StackLimitService limitService;

    /**
     * Speichert den letzten Zeitstempel (in ms) einer gesendeten Fehlermeldung pro Spieler,
     * um Chat- und Sound-Spam bei schnellem Rechtsklicken zu verhindern.
     */
    private final Map<UUID, Long> messageCooldowns = new ConcurrentHashMap<>();

    public SpawnerStackLimitListener(StackLimitConfig config, StackLimitService limitService) {
        this.config = config;
        this.limitService = limitService;
    }

    /**
     * Primaerer Hook: SmartSpawner {@link SpawnerStackEvent}.
     * <p>
     * Deckt alle Stack-Quellen von SmartSpawner ab ({@code PLACE}, {@code GUI}, {@code BLOCK_PLACE}).
     * Da {@link SpawnerStackEvent} in der SmartSpawner-API keine {@code setNewStackSize}-Methode
     * besitzt (die Felder {@code oldStackSize} und {@code newStackSize} sind {@code final}),
     * wird bei einer Limit-Ueberschreitung das Event sauber abgebrochen und zwischen
     * Fall A (Limit bereits erreicht) und Fall B (Teil-Stacking blockiert mit Restplatz-Anzeige)
     * unterschieden.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawnerStack(SpawnerStackEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        Player player = event.getPlayer();
        if (player == null || limitService.hasBypass(player)) {
            return;
        }

        int effectiveLimit = limitService.resolveEffectiveLimit(player);
        int currentStackSize = event.getOldStackSize();
        int newStackSize = event.getNewStackSize();

        // Fall A: Das aktuelle Spawner-Limit ist bereits erreicht oder ueberschritten
        if (currentStackSize >= effectiveLimit) {
            event.setCancelled(true);
            notifyLimitReached(player, effectiveLimit);
            return;
        }

        // Fall B: Teil-Stacking (z. B. per Shift-Rechtsklick oder Sneak-BlockPlace) wuerde das Limit ueberschreiten
        if (newStackSize > effectiveLimit) {
            event.setCancelled(true);
            int remaining = effectiveLimit - currentStackSize;
            notifyPartialBlocked(player, effectiveLimit, remaining);
        }
    }

    /**
     * Ergaenzender SmartSpawner-API-Hook: {@link SpawnerPlaceEvent}.
     * <p>
     * Faengt das Sneak-Platzieren eines gesamten Spawner-Stacks ab, falls die geplante
     * initiale Stack-Groesse ({@code quantity}) das effektive Limit des Spielers uebersteigt.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawnerPlace(SpawnerPlaceEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        Player player = event.getPlayer();
        if (player == null || limitService.hasBypass(player)) {
            return;
        }

        int quantity = event.getQuantity();
        if (quantity <= 1) {
            return;
        }

        int effectiveLimit = limitService.resolveEffectiveLimit(player);
        if (quantity > effectiveLimit) {
            event.setCancelled(true);
            if (effectiveLimit <= 1) {
                notifyLimitReached(player, effectiveLimit);
            } else {
                notifyPartialBlocked(player, effectiveLimit, effectiveLimit);
            }
        }
    }

    /**
     * Sekundaerer Schutz: {@link PlayerInteractEvent}.
     * <p>
     * Prueft bereits vor der SmartSpawner-Interaktionslogik (auf {@link EventPriority#NORMAL},
     * da SmartSpawner auf {@code HIGH} lauscht), ob ein Rechtsklick mit einem Spawner in der Hand
     * auf einen bestehenden SmartSpawner das Limit verletzen wuerde.
     * Dadurch wird garantiert, dass weder Items konsumiert/dupliziert werden noch ein
     * ungewollter Block-Placement-Versuch stattfindet.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }

        Block clickedBlock = event.getClickedBlock();
        if (clickedBlock == null || clickedBlock.getType() != Material.SPAWNER) {
            return;
        }

        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) {
            return;
        }

        Player player = event.getPlayer();
        ItemStack heldItem = event.getItem();
        if (heldItem == null) {
            heldItem = (hand == EquipmentSlot.OFF_HAND)
                    ? player.getInventory().getItemInOffHand()
                    : player.getInventory().getItemInMainHand();
        }
        if (heldItem == null || heldItem.getType() != Material.SPAWNER) {
            return;
        }

        if (limitService.hasBypass(player)) {
            return;
        }

        SmartSpawnerAPI api = getSmartSpawnerApiSafe();
        if (api == null) {
            return;
        }

        Location loc = clickedBlock.getLocation();
        SpawnerDataDTO spawnerData = api.getSpawnerByLocation(loc);
        if (spawnerData == null) {
            return;
        }

        int effectiveLimit = limitService.resolveEffectiveLimit(player);
        int currentStackSize = spawnerData.getStackSize();

        // Fall A: Spawner hat das Spieler-Limit bereits erreicht
        if (currentStackSize >= effectiveLimit) {
            event.setCancelled(true);
            notifyLimitReached(player, effectiveLimit);
            return;
        }

        // Fall B: Shift-Rechtsklick mit mehr Spawnern in der Hand als noch bis zum Spieler-Limit frei sind
        if (player.isSneaking()) {
            int heldAmount = heldItem.getAmount();
            int maxGlobalSpace = Math.max(0, spawnerData.getMaxStackSize() - currentStackSize);
            int plannedAddition = Math.min(heldAmount, maxGlobalSpace);

            if (currentStackSize + plannedAddition > effectiveLimit) {
                event.setCancelled(true);
                int remaining = effectiveLimit - currentStackSize;
                notifyPartialBlocked(player, effectiveLimit, remaining);
            }
        }
    }

    /**
     * Sekundaerer Schutz: {@link BlockPlaceEvent} (Anti-Dupe & Item-Schutz).
     * <p>
     * Verhindert beim Sneak-Platzieren eines neuen Spawner-Blocks auf leerem Untergrund,
     * dass mehr Spawner auf einmal platziert werden als das Spieler-Limit erlaubt.
     * Da dieser Handler auf {@link EventPriority#NORMAL} vor SmartSpawner ({@code HIGH}) laeuft,
     * greift {@code immediatelyConsumeItems} von SmartSpawner im Fehlerfall gar nicht erst ein.
     */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!config.isEnabled()) {
            return;
        }

        if (event.getBlock().getType() != Material.SPAWNER) {
            return;
        }

        Player player = event.getPlayer();
        if (!player.isSneaking() || limitService.hasBypass(player)) {
            return;
        }

        ItemStack itemInHand = event.getItemInHand();
        if (itemInHand.getType() != Material.SPAWNER || itemInHand.getAmount() <= 1) {
            return;
        }

        SmartSpawnerAPI api = getSmartSpawnerApiSafe();
        if (api != null && api.isVanillaSpawner(itemInHand)) {
            return;
        }

        int effectiveLimit = limitService.resolveEffectiveLimit(player);
        if (itemInHand.getAmount() > effectiveLimit) {
            event.setCancelled(true);
            if (effectiveLimit <= 1) {
                notifyLimitReached(player, effectiveLimit);
            } else {
                notifyPartialBlocked(player, effectiveLimit, effectiveLimit);
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        messageCooldowns.remove(event.getPlayer().getUniqueId());
    }

    public void clearCooldowns() {
        messageCooldowns.clear();
    }

    private void notifyLimitReached(Player player, int limit) {
        sendThrottledFeedback(player, config.formatLimitReached(limit));
    }

    private void notifyPartialBlocked(Player player, int limit, int remaining) {
        sendThrottledFeedback(player, config.formatPartialBlocked(limit, remaining));
    }

    private void sendThrottledFeedback(Player player, Component message) {
        long now = System.currentTimeMillis();
        long cooldown = config.getCooldownMs();
        UUID uuid = player.getUniqueId();

        Long lastSent = messageCooldowns.get(uuid);
        if (lastSent != null && (now - lastSent) < cooldown) {
            return;
        }

        messageCooldowns.put(uuid, now);
        player.sendMessage(message);
        player.playSound(player.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.8f, 1.0f);
    }

    private static SmartSpawnerAPI getSmartSpawnerApiSafe() {
        try {
            return SmartSpawnerProvider.getAPI();
        } catch (Throwable ignored) {
            return null;
        }
    }
}
