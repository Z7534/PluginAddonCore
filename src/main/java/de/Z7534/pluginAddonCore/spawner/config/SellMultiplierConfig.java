package de.Z7534.pluginAddonCore.spawner.config;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.FileConfiguration;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;

/**
 * Verwaltet die Konfiguration des Spawner-Sell-Multiplier-Moduls
 * inklusive der Live-Verkaufswert-Anzeige im SmartSpawner-GUI.
 */
public final class SellMultiplierConfig {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private final PluginAddonCore plugin;

    private boolean enabled;
    private double baseMultiplier;
    private double defaultMultiplier;
    private int roundDecimals;
    private List<String> permissionPrefixes;
    private boolean notifyPlayer;
    private String multiplierAppliedRaw;

    private boolean globalBoostEnabled;
    private double globalBoostMaxMultiplier;
    private boolean globalBoostBroadcastStart;
    private boolean globalBoostBroadcastEnd;
    private String boostStartedRaw;
    private String boostEndedRaw;
    private String boostStoppedRaw;

    private boolean guiPriceDisplayEnabled;
    private String currencySymbol;
    private boolean replaceCurrencyWithoutMultiplier;
    private String boostedFormatRaw;
    private String reducedFormatRaw;
    private String normalFormatRaw;

    public SellMultiplierConfig(PluginAddonCore plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        FileConfiguration cfg = plugin.getConfig();

        this.enabled = cfg.getBoolean("spawner-sell-multiplier.enabled", true);
        this.baseMultiplier = sanitizeNonNegative(cfg.getDouble("spawner-sell-multiplier.base-multiplier", 1.0), 1.0);
        this.defaultMultiplier = sanitizeNonNegative(cfg.getDouble("spawner-sell-multiplier.default-multiplier", 1.0), 1.0);
        this.roundDecimals = cfg.getInt("spawner-sell-multiplier.round-decimals", 2);
        this.notifyPlayer = cfg.getBoolean("spawner-sell-multiplier.notify-player", false);

        List<String> rawPrefixes = cfg.getStringList("spawner-sell-multiplier.permission-prefixes");
        if (rawPrefixes.isEmpty()) {
            rawPrefixes = List.of("pluginaddoncore.spawner.multi.");
        }
        this.permissionPrefixes = rawPrefixes.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> {
                    String trimmed = s.trim().toLowerCase(Locale.ROOT);
                    return trimmed.endsWith(".") ? trimmed : trimmed + ".";
                })
                .distinct()
                .toList();

        this.multiplierAppliedRaw = cfg.getString(
                "spawner-sell-multiplier.messages.multiplier-applied",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <gray>ᴠᴇʀᴋᴀᴜꜰꜱ-ᴍᴜʟᴛɪᴘʟɪᴋᴀᴛᴏʀ <#55C4FF>x<multiplier></#55C4FF> ᴀɴɢᴇᴡᴇɴᴅᴇᴛ (<gray><original> 🪨 <dark_gray>→ <green><final> 🪨<gray>)."
        );

        this.globalBoostEnabled = cfg.getBoolean("spawner-sell-multiplier.global-boost.enabled", true);
        this.globalBoostMaxMultiplier = Math.max(1.0, sanitizeNonNegative(cfg.getDouble("spawner-sell-multiplier.global-boost.max-multiplier", 10.0), 10.0));
        this.globalBoostBroadcastStart = cfg.getBoolean("spawner-sell-multiplier.global-boost.broadcast-start", true);
        this.globalBoostBroadcastEnd = cfg.getBoolean("spawner-sell-multiplier.global-boost.broadcast-end", true);
        this.boostStartedRaw = cfg.getString(
                "spawner-sell-multiplier.messages.boost-started",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <green>ᴇɪɴ ɢʟᴏʙᴀʟᴇʀ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ (<#55C4FF>x<multiplier></#55C4FF>) ɪꜱᴛ ꜰüʀ <white><duration> <green>ᴀᴋᴛɪᴠ!"
        );
        this.boostEndedRaw = cfg.getString(
                "spawner-sell-multiplier.messages.boost-ended",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <gray>ᴅᴇʀ ɢʟᴏʙᴀʟᴇ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ (<#55C4FF>x<multiplier></#55C4FF>) ɪꜱᴛ ᴀʙɢᴇʟᴀᴜꜰᴇɴ."
        );
        this.boostStoppedRaw = cfg.getString(
                "spawner-sell-multiplier.messages.boost-stopped",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <yellow>ᴅᴇʀ ɢʟᴏʙᴀʟᴇ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ (<#55C4FF>x<multiplier></#55C4FF>) ᴡᴜʀᴅᴇ ᴠᴏʀᴢᴇɪᴛɪɢ ʙᴇᴇɴᴅᴇᴛ."
        );

        this.guiPriceDisplayEnabled = cfg.getBoolean("spawner-sell-multiplier.gui-price-display.enabled", true);
        this.currencySymbol = cfg.getString("spawner-sell-multiplier.gui-price-display.currency-symbol", "🪨");
        this.replaceCurrencyWithoutMultiplier = cfg.getBoolean(
                "spawner-sell-multiplier.gui-price-display.replace-currency-without-multiplier",
                true
        );
        this.boostedFormatRaw = cfg.getString(
                "spawner-sell-multiplier.gui-price-display.boosted-format",
                "<gray><strikethrough><original> <currency></strikethrough></gray> <green><multiplied> <currency>"
        );
        this.reducedFormatRaw = cfg.getString(
                "spawner-sell-multiplier.gui-price-display.reduced-format",
                "<gray><strikethrough><original> <currency></strikethrough></gray> <red><multiplied> <currency>"
        );
        this.normalFormatRaw = cfg.getString(
                "spawner-sell-multiplier.gui-price-display.normal-format",
                "<green><original> <currency>"
        );
    }

    public boolean isEnabled() {
        return enabled;
    }

    public double getBaseMultiplier() {
        return baseMultiplier;
    }

    public double getDefaultMultiplier() {
        return defaultMultiplier;
    }

    public int getRoundDecimals() {
        return roundDecimals;
    }

    public List<String> getPermissionPrefixes() {
        return permissionPrefixes;
    }

    public boolean isNotifyPlayer() {
        return notifyPlayer;
    }

    public boolean isGlobalBoostEnabled() {
        return enabled && globalBoostEnabled;
    }

    public double getGlobalBoostMaxMultiplier() {
        return globalBoostMaxMultiplier;
    }

    public boolean isGlobalBoostBroadcastStart() {
        return globalBoostBroadcastStart;
    }

    public boolean isGlobalBoostBroadcastEnd() {
        return globalBoostBroadcastEnd;
    }

    public Component formatBoostStarted(double multiplier, String duration, String starter) {
        return MINI_MESSAGE.deserialize(
                boostStartedRaw,
                Placeholder.unparsed("multiplier", formatCleanNumber(multiplier)),
                Placeholder.unparsed("duration", duration),
                Placeholder.unparsed("starter", starter != null ? starter : "Server")
        );
    }

    public Component formatBoostEnded(double multiplier) {
        return MINI_MESSAGE.deserialize(
                boostEndedRaw,
                Placeholder.unparsed("multiplier", formatCleanNumber(multiplier))
        );
    }

    public Component formatBoostStopped(double multiplier) {
        return MINI_MESSAGE.deserialize(
                boostStoppedRaw,
                Placeholder.unparsed("multiplier", formatCleanNumber(multiplier))
        );
    }

    public boolean isGuiPriceDisplayEnabled() {
        return enabled && guiPriceDisplayEnabled;
    }

    public String getCurrencySymbol() {
        return currencySymbol;
    }

    public boolean isReplaceCurrencyWithoutMultiplier() {
        return replaceCurrencyWithoutMultiplier;
    }

    public Component formatMultiplierApplied(double multiplier, double originalAmount, double finalAmount) {
        return MINI_MESSAGE.deserialize(
                multiplierAppliedRaw,
                Placeholder.unparsed("multiplier", formatCleanNumber(multiplier)),
                Placeholder.unparsed("original", formatCleanNumber(originalAmount)),
                Placeholder.unparsed("final", formatCleanNumber(finalAmount))
        );
    }

    /**
     * Erstellt die MiniMessage-Komponente fuer den Verkaufswert im SmartSpawner-GUI.
     * Verhindert das Vererben von {@code strikethrough} auf nachfolgende Elemente.
     */
    public Component formatGuiPrice(
            String originalFormatted,
            String multipliedFormatted,
            double multiplier,
            boolean showStrikethroughComparison
    ) {
        String template;
        if (!showStrikethroughComparison) {
            template = normalFormatRaw;
        } else if (multiplier < 1.0) {
            template = reducedFormatRaw;
        } else {
            template = boostedFormatRaw;
        }

        Component parsed = MINI_MESSAGE.deserialize(
                template,
                Placeholder.unparsed("original", originalFormatted),
                Placeholder.unparsed("multiplied", multipliedFormatted),
                Placeholder.unparsed("multiplier", formatCleanNumber(multiplier)),
                Placeholder.unparsed("currency", currencySymbol)
        );
        return Component.empty()
                .decoration(TextDecoration.STRIKETHROUGH, false)
                .decoration(TextDecoration.ITALIC, false)
                .append(parsed);
    }

    public static String formatCleanNumber(double value) {
        if (!Double.isFinite(value) || value == 0.0) {
            return "0";
        }
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }

    private static double sanitizeNonNegative(double value, double fallback) {
        if (!Double.isFinite(value) || value < 0.0) {
            return fallback;
        }
        return value;
    }
}
