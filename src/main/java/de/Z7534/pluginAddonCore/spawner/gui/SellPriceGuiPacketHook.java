package de.Z7534.pluginAddonCore.spawner.gui;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.ProtocolManager;
import com.comphenix.protocol.events.ListenerPriority;
import com.comphenix.protocol.events.PacketAdapter;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.events.PacketEvent;
import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.service.SellMultiplierService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ProtocolLib-Packet-Filter fuer die Live-Anzeige des Verkaufswerts im SmartSpawner-GUI.
 * <p>
 * Schreibt ausgehende {@code WINDOW_ITEMS}- und {@code SET_SLOT}-Pakete clientseitig um,
 * ohne die serverseitigen {@link ItemStack}s von SmartSpawner zu veraendern. Dadurch aktualisiert
 * sich der angezeigte Wert sofort bei jedem Spawn, jeder Entnahme und jedem Timer-Tick (auf &amp; ab),
 * mit durchgestrichenem Originalwert und neuem multipliziertem Wert in Steinen ({@code 🪨}).
 */
public final class SellPriceGuiPacketHook {

    private static final double EPSILON = 1e-9;
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    // Matcht z. B. "$24.9M", "$ 1.2K", "$0", "$1,250.50", "€500"
    private static final Pattern PREFIX_CURRENCY_PRICE =
            Pattern.compile("[$€]\\s*(\\d+(?:[.,]\\d+)*[kKmMbBtT]?)");

    // Matcht z. B. "24.9M 🪨", "24.9M Steine", "24.9M$"
    private static final Pattern SUFFIX_CURRENCY_PRICE =
            Pattern.compile("(\\d+(?:[.,]\\d+)*[kKmMbBtT]?)\\s*(?:[$€🪨]|(?i:steine))");

    private static final List<String> PRICE_LINE_KEYWORDS = List.of(
            "verkaufswert",
            "sell value",
            "gesamtwert",
            "estimated total",
            "geld",
            "money",
            "preis",
            "price"
    );

    private final PluginAddonCore plugin;
    private final SellMultiplierConfig config;
    private final SellMultiplierService multiplierService;
    private final SellPriceGuiTrackingListener trackingListener;
    private PacketAdapter listener;

    public SellPriceGuiPacketHook(
            PluginAddonCore plugin,
            SellMultiplierConfig config,
            SellMultiplierService multiplierService,
            SellPriceGuiTrackingListener trackingListener
    ) {
        this.plugin = plugin;
        this.config = config;
        this.multiplierService = multiplierService;
        this.trackingListener = trackingListener;
        register();
    }

    private void register() {
        ProtocolManager manager = ProtocolLibrary.getProtocolManager();
        this.listener = new PacketAdapter(
                plugin,
                ListenerPriority.NORMAL,
                PacketType.Play.Server.OPEN_WINDOW,
                PacketType.Play.Server.WINDOW_ITEMS,
                PacketType.Play.Server.SET_SLOT
        ) {
            @Override
            public void onPacketSending(PacketEvent event) {
                if (!config.isGuiPriceDisplayEnabled()) {
                    return;
                }
                try {
                    handlePacket(event);
                } catch (Throwable t) {
                    plugin.getLogger().fine("Fehler im Sell-Price-GUI-Packet-Filter: " + t.getMessage());
                }
            }
        };
        manager.addPacketListener(listener);
    }

    public void unregister() {
        if (listener != null) {
            try {
                ProtocolLibrary.getProtocolManager().removePacketListener(listener);
            } catch (Throwable ignored) {
            }
            listener = null;
        }
    }

    private void handlePacket(PacketEvent event) {
        Player player = event.getPlayer();
        if (player == null) {
            return;
        }

        ActivePriceGuiSession session = trackingListener.getSession(player.getUniqueId());
        if (session == null) {
            return;
        }

        PacketType type = event.getPacketType();
        if (type == PacketType.Play.Server.OPEN_WINDOW) {
            Integer containerId = event.getPacket().getIntegers().readSafely(0);
            if (containerId != null && containerId > 0) {
                session.setContainerId(containerId);
            }
            return;
        }

        double multiplier = session.getMultiplier();
        boolean hasMultiplier = Math.abs(multiplier - 1.0) >= EPSILON;
        if (!hasMultiplier && !config.isReplaceCurrencyWithoutMultiplier()) {
            return;
        }

        if (type == PacketType.Play.Server.WINDOW_ITEMS) {
            handleWindowItems(event, session, multiplier, hasMultiplier);
        } else if (type == PacketType.Play.Server.SET_SLOT) {
            handleSetSlot(event, session, multiplier, hasMultiplier);
        }
    }

    private void handleWindowItems(
            PacketEvent event,
            ActivePriceGuiSession session,
            double multiplier,
            boolean hasMultiplier
    ) {
        PacketContainer packet = event.getPacket();
        Integer containerId = packet.getIntegers().readSafely(0);
        if (containerId == null || !session.matchesContainerId(containerId)) {
            return;
        }

        List<ItemStack> items = packet.getItemListModifier().readSafely(0);
        if (items == null || items.isEmpty()) {
            return;
        }

        double liveOriginalValue = SmartSpawnerPriceBridge.getLiveAccumulatedSellValue(session.getSpawnerData());
        int limit = Math.min(items.size(), session.getTopInventorySize());

        List<ItemStack> modified = null;
        for (int slot = 0; slot < limit; slot++) {
            ItemStack rewritten = rewriteItemIfNeeded(items.get(slot), liveOriginalValue, multiplier, hasMultiplier);
            if (rewritten != null) {
                if (modified == null) {
                    modified = new ArrayList<>(items);
                }
                modified.set(slot, rewritten);
            }
        }

        if (modified != null) {
            PacketContainer cloned = packet.shallowClone();
            cloned.getItemListModifier().write(0, modified);
            event.setPacket(cloned);
        }
    }

    private void handleSetSlot(
            PacketEvent event,
            ActivePriceGuiSession session,
            double multiplier,
            boolean hasMultiplier
    ) {
        PacketContainer packet = event.getPacket();
        Integer containerId = packet.getIntegers().readSafely(0);
        if (containerId == null || !session.matchesContainerId(containerId)) {
            return;
        }

        Integer slot = packet.getIntegers().readSafely(2);
        if (slot == null || slot < 0 || slot >= session.getTopInventorySize()) {
            return;
        }

        ItemStack original = packet.getItemModifier().readSafely(0);
        double liveOriginalValue = SmartSpawnerPriceBridge.getLiveAccumulatedSellValue(session.getSpawnerData());
        ItemStack rewritten = rewriteItemIfNeeded(original, liveOriginalValue, multiplier, hasMultiplier);
        if (rewritten != null) {
            PacketContainer cloned = packet.shallowClone();
            cloned.getItemModifier().write(0, rewritten);
            event.setPacket(cloned);
        }
    }

    private @Nullable ItemStack rewriteItemIfNeeded(
            @Nullable ItemStack item,
            double liveOriginalValue,
            double multiplier,
            boolean hasMultiplier
    ) {
        if (item == null || item.getType().isAir() || !item.hasItemMeta()) {
            return null;
        }

        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return null;
        }

        List<Component> lore = meta.lore();
        if (lore == null || lore.isEmpty()) {
            return null;
        }

        List<Component> updatedLore = null;
        for (int i = 0; i < lore.size(); i++) {
            Component line = lore.get(i);
            if (line == null) {
                continue;
            }
            Component rewrittenLine = rewritePriceLine(line, liveOriginalValue, multiplier, hasMultiplier);
            if (rewrittenLine != null) {
                if (updatedLore == null) {
                    updatedLore = new ArrayList<>(lore);
                }
                updatedLore.set(i, rewrittenLine);
            }
        }

        if (updatedLore == null) {
            return null;
        }

        ItemStack cloned = item.clone();
        ItemMeta clonedMeta = cloned.getItemMeta();
        if (clonedMeta == null) {
            return null;
        }
        clonedMeta.lore(updatedLore);
        cloned.setItemMeta(clonedMeta);
        return cloned;
    }

    private @Nullable Component rewritePriceLine(
            Component line,
            double liveOriginalValue,
            double multiplier,
            boolean hasMultiplier
    ) {
        String plain = PLAIN.serialize(line);
        if (plain.isBlank()) {
            return null;
        }

        Pattern matchedPattern = null;
        String matchedNumberText = null;

        Matcher prefixMatcher = PREFIX_CURRENCY_PRICE.matcher(plain);
        if (prefixMatcher.find()) {
            matchedPattern = PREFIX_CURRENCY_PRICE;
            matchedNumberText = prefixMatcher.group(1);
        } else {
            Matcher suffixMatcher = SUFFIX_CURRENCY_PRICE.matcher(plain);
            if (suffixMatcher.find()) {
                matchedPattern = SUFFIX_CURRENCY_PRICE;
                matchedNumberText = suffixMatcher.group(1);
            } else if (Double.isFinite(liveOriginalValue) && containsPriceKeyword(plain)) {
                String expectedFormatted = SmartSpawnerPriceBridge.formatNumber(liveOriginalValue);
                Pattern numberOnly = Pattern.compile("(?<![\\d.,])" + Pattern.quote(expectedFormatted) + "(?![\\d.,%])");
                if (numberOnly.matcher(plain).find()) {
                    matchedPattern = numberOnly;
                    matchedNumberText = expectedFormatted;
                }
            }
        }

        if (matchedPattern == null || matchedNumberText == null) {
            return null;
        }

        double rawOriginal;
        String originalFormatted;
        if (Double.isFinite(liveOriginalValue) && liveOriginalValue >= 0.0) {
            rawOriginal = liveOriginalValue;
            originalFormatted = SmartSpawnerPriceBridge.formatNumber(rawOriginal);
        } else {
            rawOriginal = parseCompactNumber(matchedNumberText);
            if (!Double.isFinite(rawOriginal) || rawOriginal < 0.0) {
                return null;
            }
            originalFormatted = matchedNumberText;
        }

        double multipliedAmount = hasMultiplier
                ? multiplierService.calculateFinalAmount(rawOriginal, multiplier)
                : rawOriginal;
        String multipliedFormatted = SmartSpawnerPriceBridge.formatNumber(multipliedAmount);

        boolean showStrikethroughComparison = hasMultiplier
                && rawOriginal > 0.0
                && !originalFormatted.equals(multipliedFormatted);

        Component replacement = config.formatGuiPrice(
                originalFormatted,
                multipliedFormatted,
                multiplier,
                showStrikethroughComparison
        );

        Component replaced = line.replaceText(TextReplacementConfig.builder()
                .match(matchedPattern)
                .once()
                .replacement(replacement)
                .build());

        if (!replaced.equals(line)) {
            return replaced;
        }

        // Fallback falls "$" und die Zahl im Layout ueber zwei getrennte TextComponents verteilt waren
        Component strippedCurrency = line.replaceText(TextReplacementConfig.builder()
                .match(Pattern.compile("[$€]\\s*"))
                .once()
                .replacement("")
                .build());
        Component fallbackReplaced = strippedCurrency.replaceText(TextReplacementConfig.builder()
                .matchLiteral(matchedNumberText)
                .once()
                .replacement(replacement)
                .build());

        return !fallbackReplaced.equals(line) ? fallbackReplaced : null;
    }

    private static boolean containsPriceKeyword(String plainLine) {
        String lower = plainLine.toLowerCase(Locale.ROOT);
        for (String keyword : PRICE_LINE_KEYWORDS) {
            if (lower.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static double parseCompactNumber(String raw) {
        if (raw == null || raw.isBlank()) {
            return Double.NaN;
        }
        String trimmed = raw.trim();
        double factor = 1.0;
        char last = Character.toUpperCase(trimmed.charAt(trimmed.length() - 1));
        if (last == 'K' || last == 'M' || last == 'B' || last == 'T') {
            factor = switch (last) {
                case 'K' -> 1_000.0;
                case 'M' -> 1_000_000.0;
                case 'B' -> 1_000_000_000.0;
                case 'T' -> 1_000_000_000_000.0;
                default -> 1.0;
            };
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }

        // Tausendertrennzeichen vs. Dezimalkomma sauber behandeln
        String normalized;
        int lastDot = trimmed.lastIndexOf('.');
        int lastComma = trimmed.lastIndexOf(',');
        if (lastComma > lastDot) {
            normalized = trimmed.replace(".", "").replace(',', '.');
        } else {
            normalized = trimmed.replace(",", "");
        }

        try {
            double base = Double.parseDouble(normalized);
            return Double.isFinite(base) ? base * factor : Double.NaN;
        } catch (NumberFormatException ignored) {
            return Double.NaN;
        }
    }
}
