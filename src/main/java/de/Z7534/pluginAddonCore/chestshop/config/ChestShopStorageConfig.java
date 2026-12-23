package de.Z7534.pluginAddonCore.chestshop.config;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Verwaltet alle konfigurierbaren Einstellungen des PhoenixShop Multi-Page ChestShop-Moduls.
 */
public final class ChestShopStorageConfig {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    public static final int SLOTS_PER_PAGE = 45;

    private final PluginAddonCore plugin;
    private final PhoenixShopPrefixProvider prefixProvider;

    private boolean enabled;
    private int defaultPages;
    private int maxPages;
    private boolean openGuiForSinglePage;
    private double bothModeStockRatio;
    private double itemPaymentFreeRatio;
    private List<String> permissionPrefixes;
    private List<String> bypassPermissions;

    private boolean usePhoenixShopPrefix;
    private String fallbackPrefixRaw;

    private String guiTitleRaw;
    private String previousPageNameRaw;
    private String nextPageNameRaw;
    private String infoItemNameRaw;
    private List<String> infoItemLoreRaw;
    private String lockedPageBannerRaw;
    private Material fillerMaterial;
    private Material lockedFillerMaterial;

    private String shopInUseRaw;
    private String shopBeingRestockedRaw;
    private String pageLockedWithdrawOnlyRaw;
    private String extraItemsDroppedRaw;
    private String reloadSuccessRaw;
    private String noPermissionRaw;

    private boolean offlineReportEnabled;
    private long offlineReportJoinDelayTicks;
    private String reportCurrencySymbol;
    private boolean lowStockEnabled;
    private int lowStockThreshold;
    private long lowStockCooldownSeconds;

    private String shopLowStockAlertRaw;
    private String shopEmptyAlertRaw;
    private String offlineReportHeaderRaw;
    private String offlineReportSalesRaw;
    private String offlineReportPurchasesRaw;
    private String offlineReportItemTradesRaw;
    private String offlineReportLowStockHeaderRaw;
    private String offlineReportLowStockLineRaw;

    public ChestShopStorageConfig(PluginAddonCore plugin, PhoenixShopPrefixProvider prefixProvider) {
        this.plugin = plugin;
        this.prefixProvider = prefixProvider;
        load();
    }

    public void load() {
        FileConfiguration cfg = plugin.getConfig();
        String base = "phoenixshop-chestshop-pages.";

        this.enabled = cfg.getBoolean(base + "enabled", true);
        this.maxPages = Math.max(1, Math.min(100, cfg.getInt(base + "max-pages", 10)));
        this.defaultPages = Math.max(1, Math.min(this.maxPages, cfg.getInt(base + "default-pages", 1)));
        this.openGuiForSinglePage = cfg.getBoolean(base + "open-gui-for-single-page", false);
        this.bothModeStockRatio = clamp(cfg.getDouble(base + "both-mode-stock-ratio", 0.5), 0.1, 0.9);
        this.itemPaymentFreeRatio = clamp(cfg.getDouble(base + "item-payment-free-ratio", 0.2), 0.05, 0.5);

        List<String> rawPrefixes = cfg.getStringList(base + "permission-prefixes");
        if (rawPrefixes.isEmpty()) {
            rawPrefixes = List.of("pluginaddoncore.chestshop.pages.");
        }
        this.permissionPrefixes = rawPrefixes.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> {
                    String trimmed = s.trim().toLowerCase(Locale.ROOT);
                    return trimmed.endsWith(".") ? trimmed : trimmed + ".";
                })
                .distinct()
                .toList();

        List<String> rawBypasses = cfg.getStringList(base + "bypass-permissions");
        if (rawBypasses.isEmpty()) {
            rawBypasses = List.of("pluginaddoncore.chestshop.pages.bypass");
        }
        this.bypassPermissions = rawBypasses.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();

        this.usePhoenixShopPrefix = cfg.getBoolean(base + "use-phoenixshop-prefix", true);
        this.fallbackPrefixRaw = cfg.getString(base + "fallback-prefix", "&#7852A9&lPhoenixShop &8» &7");
        this.prefixProvider.configure(this.usePhoenixShopPrefix, this.fallbackPrefixRaw);

        String gui = base + "gui.";
        this.guiTitleRaw = cfg.getString(
                gui + "title",
                "<dark_gray>ChestShop Lager <dark_gray>(<#B28DFF>Seite <page>/<max_pages><dark_gray>)"
        );
        this.previousPageNameRaw = cfg.getString(gui + "previous-page-name", "<#B28DFF>◀ Vorherige Seite <dark_gray>(<gray><target_page><dark_gray>)");
        this.nextPageNameRaw = cfg.getString(gui + "next-page-name", "<#B28DFF>Nächste Seite ▶ <dark_gray>(<gray><target_page><dark_gray>)");
        this.infoItemNameRaw = cfg.getString(gui + "info-name", "<#B28DFF><bold>ChestShop Lager</bold>");
        List<String> configuredLore = cfg.getStringList(gui + "info-lore");
        if (configuredLore.isEmpty()) {
            configuredLore = List.of(
                    "<gray>Seite: <#B28DFF><page> <dark_gray>/ <#B28DFF><max_pages>",
                    "<gray>Erlaubte Seiten: <#B28DFF><allowed_pages>",
                    "<gray>Gesamtbestand: <green><total_items> Items <dark_gray>(<gray><used_slots>/<total_slots> Slots<dark_gray>)",
                    "<gray>Modus: <white><mode>",
                    "",
                    "<dark_gray>Items werden automatisch mit der",
                    "<dark_gray>Shop-Kiste synchronisiert."
            );
        }
        this.infoItemLoreRaw = List.copyOf(configuredLore);
        this.lockedPageBannerRaw = cfg.getString(
                gui + "locked-page-line",
                "<red>⚠ Seite über Limit – nur Entnahme möglich!"
        );
        this.fillerMaterial = parseMaterial(cfg.getString(gui + "filler-material", "GRAY_STAINED_GLASS_PANE"), Material.GRAY_STAINED_GLASS_PANE);
        this.lockedFillerMaterial = parseMaterial(cfg.getString(gui + "locked-filler-material", "RED_STAINED_GLASS_PANE"), Material.RED_STAINED_GLASS_PANE);

        String msg = base + "messages.";
        this.shopInUseRaw = cfg.getString(
                msg + "shop-in-use",
                "<prefix><red>Dieses ChestShop-Lager wird gerade von <white><player> <red>bearbeitet."
        );
        this.shopBeingRestockedRaw = cfg.getString(
                msg + "shop-being-restocked",
                "<prefix><yellow>Dieser Shop wird gerade vom Besitzer nachgefüllt. Bitte versuche es gleich erneut."
        );
        this.pageLockedWithdrawOnlyRaw = cfg.getString(
                msg + "page-locked-withdraw-only",
                "<prefix><red>Diese Seite liegt über deinem aktuellen Seiten-Limit (<white><limit><red>) – du kannst nur noch Items entnehmen."
        );
        this.extraItemsDroppedRaw = cfg.getString(
                msg + "extra-items-dropped",
                "<prefix><gray>Es wurden <#B28DFF><count> <gray>Item(s) aus den zusätzlichen Shop-Seiten gedroppt."
        );
        this.reloadSuccessRaw = cfg.getString(
                msg + "reload-success",
                "<prefix><green>Die ChestShop-Konfiguration wurde erfolgreich neu geladen."
        );
        this.noPermissionRaw = cfg.getString(
                msg + "no-permission",
                "<prefix><red>Dazu hast du keine Berechtigung."
        );

        String notif = base + "notifications.";
        this.offlineReportEnabled = cfg.getBoolean(notif + "offline-report-enabled", true);
        this.offlineReportJoinDelayTicks = Math.max(1L, cfg.getLong(notif + "join-delay-ticks", 40L));
        this.reportCurrencySymbol = cfg.getString(notif + "currency-symbol", "$");
        this.lowStockEnabled = cfg.getBoolean(notif + "low-stock-enabled", true);
        this.lowStockThreshold = Math.max(0, cfg.getInt(notif + "low-stock-threshold", 64));
        this.lowStockCooldownSeconds = Math.max(5L, cfg.getLong(notif + "low-stock-cooldown-seconds", 300L));

        this.shopLowStockAlertRaw = cfg.getString(
                msg + "shop-low-stock",
                "<prefix><yellow>ᴅᴇɪɴ ꜱʜᴏᴘ (<white><item><yellow>) ʙᴇɪ <gray><coords> <yellow>ɪꜱᴛ ꜰᴀꜱᴛ ʟᴇᴇʀ (<#B28DFF><remaining> <yellow>üʙʀɪɢ)!"
        );
        this.shopEmptyAlertRaw = cfg.getString(
                msg + "shop-empty",
                "<prefix><red>ᴅᴇɪɴ ꜱʜᴏᴘ (<white><item><red>) ʙᴇɪ <gray><coords> <red>ɪꜱᴛ ᴊᴇᴛᴢᴛ ʟᴇᴇʀ!"
        );
        this.offlineReportHeaderRaw = cfg.getString(
                msg + "offline-report-header",
                "<prefix><gray>ᴡäʜʀᴇɴᴅ ᴅᴜ ᴏꜰꜰʟɪɴᴇ ᴡᴀʀꜱᴛ, ɢᴀʙ ᴇꜱ ᴀᴋᴛɪᴠɪᴛäᴛ ɪɴ ᴅᴇɪɴᴇɴ ꜱʜᴏᴘꜱ:"
        );
        this.offlineReportSalesRaw = cfg.getString(
                msg + "offline-report-sales",
                "<dark_gray> • <green>ᴠᴇʀᴋäᴜꜰᴇ: <white><count>× <dark_gray>(<gray><items> ɪᴛᴇᴍꜱ<dark_gray>) <gray>ꜰüʀ <green><revenue><currency>"
        );
        this.offlineReportPurchasesRaw = cfg.getString(
                msg + "offline-report-purchases",
                "<dark_gray> • <#B28DFF>ᴀɴᴋäᴜꜰᴇ: <white><count>× <dark_gray>(<gray><items> ɪᴛᴇᴍꜱ<dark_gray>) <gray>ꜰüʀ <yellow><spent><currency>"
        );
        this.offlineReportItemTradesRaw = cfg.getString(
                msg + "offline-report-item-trades",
                "<dark_gray> • <aqua>ɪᴛᴇᴍ-ᴛᴀᴜꜱᴄʜ: <white><count>× ʜᴀɴᴅᴇʟ"
        );
        this.offlineReportLowStockHeaderRaw = cfg.getString(
                msg + "offline-report-low-stock-header",
                "<dark_gray> • <yellow>ꜰᴀꜱᴛ ʟᴇᴇʀᴇ / ʟᴇᴇʀᴇ ꜱʜᴏᴘꜱ: <red><count>"
        );
        this.offlineReportLowStockLineRaw = cfg.getString(
                msg + "offline-report-low-stock-line",
                "<dark_gray>   ↳ <white><item> <dark_gray>(<red><remaining> üʙʀɪɢ<dark_gray>) <gray>ʙᴇɪ <white><coords>"
        );
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getDefaultPages() {
        return defaultPages;
    }

    public int getMaxPages() {
        return maxPages;
    }

    public boolean isOpenGuiForSinglePage() {
        return openGuiForSinglePage;
    }

    public double getBothModeStockRatio() {
        return bothModeStockRatio;
    }

    public double getItemPaymentFreeRatio() {
        return itemPaymentFreeRatio;
    }

    public List<String> getPermissionPrefixes() {
        return permissionPrefixes;
    }

    public List<String> getBypassPermissions() {
        return bypassPermissions;
    }

    public Material getFillerMaterial() {
        return fillerMaterial;
    }

    public Material getLockedFillerMaterial() {
        return lockedFillerMaterial;
    }

    public PhoenixShopPrefixProvider getPrefixProvider() {
        return prefixProvider;
    }

    public Component getLivePrefix() {
        return prefixProvider.getPrefix();
    }

    public Component formatGuiTitle(int page, int maxPages) {
        return MINI_MESSAGE.deserialize(
                guiTitleRaw,
                Placeholder.unparsed("page", String.valueOf(page)),
                Placeholder.unparsed("max_pages", String.valueOf(maxPages))
        );
    }

    public Component formatPreviousPageName(int targetPage) {
        return noItalic(MINI_MESSAGE.deserialize(
                previousPageNameRaw,
                Placeholder.unparsed("target_page", String.valueOf(targetPage))
        ));
    }

    public Component formatNextPageName(int targetPage) {
        return noItalic(MINI_MESSAGE.deserialize(
                nextPageNameRaw,
                Placeholder.unparsed("target_page", String.valueOf(targetPage))
        ));
    }

    public Component formatInfoName() {
        return noItalic(MINI_MESSAGE.deserialize(infoItemNameRaw));
    }

    public List<Component> formatInfoLore(
            int page,
            int viewablePages,
            int allowedPages,
            int totalItems,
            int usedSlots,
            int totalSlots,
            String mode,
            boolean lockedPage
    ) {
        TagResolver resolver = TagResolver.resolver(
                Placeholder.unparsed("page", String.valueOf(page)),
                Placeholder.unparsed("max_pages", String.valueOf(viewablePages)),
                Placeholder.unparsed("allowed_pages", String.valueOf(allowedPages)),
                Placeholder.unparsed("total_items", String.valueOf(totalItems)),
                Placeholder.unparsed("used_slots", String.valueOf(usedSlots)),
                Placeholder.unparsed("total_slots", String.valueOf(totalSlots)),
                Placeholder.unparsed("mode", mode != null ? mode : "UNKNOWN")
        );
        List<Component> result = new ArrayList<>(infoItemLoreRaw.size() + 2);
        for (String line : infoItemLoreRaw) {
            result.add(noItalic(MINI_MESSAGE.deserialize(line, resolver)));
        }
        if (lockedPage) {
            result.add(Component.empty());
            result.add(noItalic(MINI_MESSAGE.deserialize(lockedPageBannerRaw, resolver)));
        }
        return result;
    }

    public Component formatShopInUse(String viewerName) {
        return formatWithPrefix(shopInUseRaw, Placeholder.unparsed("player", viewerName));
    }

    public Component formatShopBeingRestocked() {
        return formatWithPrefix(shopBeingRestockedRaw);
    }

    public Component formatPageLockedWithdrawOnly(int limit) {
        return formatWithPrefix(pageLockedWithdrawOnlyRaw, Placeholder.unparsed("limit", String.valueOf(limit)));
    }

    public Component formatExtraItemsDropped(int count) {
        return formatWithPrefix(extraItemsDroppedRaw, Placeholder.unparsed("count", String.valueOf(count)));
    }

    public Component formatReloadSuccess() {
        return formatWithPrefix(reloadSuccessRaw);
    }

    public Component formatNoPermission() {
        return formatWithPrefix(noPermissionRaw);
    }

    public boolean isOfflineReportEnabled() {
        return offlineReportEnabled;
    }

    public long getOfflineReportJoinDelayTicks() {
        return offlineReportJoinDelayTicks;
    }

    public String getReportCurrencySymbol() {
        return reportCurrencySymbol;
    }

    public boolean isLowStockEnabled() {
        return lowStockEnabled;
    }

    public int getLowStockThreshold() {
        return lowStockThreshold;
    }

    public long getLowStockCooldownSeconds() {
        return lowStockCooldownSeconds;
    }

    public Component formatShopLowStockAlert(String itemName, int remaining, String coords) {
        return formatWithPrefix(
                shopLowStockAlertRaw,
                Placeholder.unparsed("item", itemName),
                Placeholder.unparsed("remaining", String.valueOf(remaining)),
                Placeholder.unparsed("coords", coords)
        );
    }

    public Component formatShopEmptyAlert(String itemName, String coords) {
        return formatWithPrefix(
                shopEmptyAlertRaw,
                Placeholder.unparsed("item", itemName),
                Placeholder.unparsed("coords", coords)
        );
    }

    public Component formatOfflineReportHeader() {
        return formatWithPrefix(offlineReportHeaderRaw);
    }

    public Component formatOfflineReportSales(int count, int items, String revenue, String currency) {
        return MINI_MESSAGE.deserialize(
                offlineReportSalesRaw,
                Placeholder.unparsed("count", String.valueOf(count)),
                Placeholder.unparsed("items", String.valueOf(items)),
                Placeholder.unparsed("revenue", revenue),
                Placeholder.unparsed("currency", currency)
        );
    }

    public Component formatOfflineReportPurchases(int count, int items, String spent, String currency) {
        return MINI_MESSAGE.deserialize(
                offlineReportPurchasesRaw,
                Placeholder.unparsed("count", String.valueOf(count)),
                Placeholder.unparsed("items", String.valueOf(items)),
                Placeholder.unparsed("spent", spent),
                Placeholder.unparsed("currency", currency)
        );
    }

    public Component formatOfflineReportItemTrades(int count) {
        return MINI_MESSAGE.deserialize(
                offlineReportItemTradesRaw,
                Placeholder.unparsed("count", String.valueOf(count))
        );
    }

    public Component formatOfflineReportLowStockHeader(int count) {
        return MINI_MESSAGE.deserialize(
                offlineReportLowStockHeaderRaw,
                Placeholder.unparsed("count", String.valueOf(count))
        );
    }

    public Component formatOfflineReportLowStockLine(String itemName, int remaining, String coords) {
        return MINI_MESSAGE.deserialize(
                offlineReportLowStockLineRaw,
                Placeholder.unparsed("item", itemName),
                Placeholder.unparsed("remaining", String.valueOf(remaining)),
                Placeholder.unparsed("coords", coords)
        );
    }

    public Component formatPrefixed(String miniMessageBody, TagResolver... resolvers) {
        Component body = resolvers.length == 0
                ? MINI_MESSAGE.deserialize(miniMessageBody)
                : MINI_MESSAGE.deserialize(miniMessageBody, TagResolver.resolver(resolvers));
        return Component.empty().append(getLivePrefix()).append(body);
    }

    private Component formatWithPrefix(String rawTemplate, TagResolver... extraResolvers) {
        TagResolver prefixTag = Placeholder.component("prefix", getLivePrefix());
        if (extraResolvers.length == 0) {
            return MINI_MESSAGE.deserialize(rawTemplate, prefixTag);
        }
        TagResolver[] all = new TagResolver[extraResolvers.length + 1];
        all[0] = prefixTag;
        System.arraycopy(extraResolvers, 0, all, 1, extraResolvers.length);
        return MINI_MESSAGE.deserialize(rawTemplate, TagResolver.resolver(all));
    }

    private static Component noItalic(Component component) {
        return Component.empty().decoration(TextDecoration.ITALIC, false).append(component);
    }

    private static double clamp(double value, double min, double max) {
        if (!Double.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static Material parseMaterial(String name, Material fallback) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        Material mat = Material.matchMaterial(name.trim());
        return (mat != null && mat.isItem()) ? mat : fallback;
    }
}
