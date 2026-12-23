package de.Z7534.pluginAddonCore.chestshop.service;

import com.phoenixplugins.phoenixshop.api.events.PlayerShopTradeEvent;
import com.phoenixplugins.phoenixshop.api.events.TransactionKind;
import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Verwaltet Offline-Verkaufsberichte (beim Join des Shop-Besitzers) sowie
 * Echtzeit-Warnungen bei niedrigem/leerem Bestand in Multi-Page-ChestShops.
 */
public final class ChestShopNotificationManager implements Listener {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();

    private final PluginAddonCore plugin;
    private final ChestShopStorageConfig config;
    private final File reportsFile;

    private final Map<UUID, OfflineShopReport> pendingReports = new HashMap<>();
    private final Map<String, Long> lowStockCooldowns = new HashMap<>();
    private final Map<String, Boolean> wasZeroNotified = new HashMap<>();

    private boolean dirty = false;

    public ChestShopNotificationManager(PluginAddonCore plugin, ChestShopStorageConfig config) {
        this.plugin = plugin;
        this.config = config;
        this.reportsFile = new File(plugin.getDataFolder(), "chestshop-reports.yml");
    }

    public void load() {
        pendingReports.clear();
        dirty = false;

        if (!reportsFile.isFile()) {
            return;
        }

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(reportsFile);
        ConfigurationSection section = yaml.getConfigurationSection("reports");
        if (section == null) {
            return;
        }

        for (String key : section.getKeys(false)) {
            UUID ownerUuid;
            try {
                ownerUuid = UUID.fromString(key);
            } catch (IllegalArgumentException ignored) {
                continue;
            }
            ConfigurationSection sec = section.getConfigurationSection(key);
            if (sec == null) {
                continue;
            }
            OfflineShopReport report = new OfflineShopReport();
            report.salesCount = sec.getInt("sales-count", 0);
            report.salesItems = sec.getInt("sales-items", 0);
            report.salesRevenue = sec.getDouble("sales-revenue", 0.0);
            report.purchasesCount = sec.getInt("purchases-count", 0);
            report.purchasesItems = sec.getInt("purchases-items", 0);
            report.purchasesSpent = sec.getDouble("purchases-spent", 0.0);
            report.itemTradesCount = sec.getInt("item-trades-count", 0);

            ConfigurationSection lowSec = sec.getConfigurationSection("low-stock");
            if (lowSec != null) {
                for (String shopEnc : lowSec.getKeys(false)) {
                    ConfigurationSection s = lowSec.getConfigurationSection(shopEnc);
                    if (s == null) {
                        continue;
                    }
                    String signKey = s.getString("sign-key", shopEnc);
                    String itemName = s.getString("item-name", "Item");
                    int remaining = s.getInt("remaining", 0);
                    report.lowStockShops.put(signKey, new LowStockEntry(signKey, itemName, remaining));
                }
            }

            if (!report.isEmpty()) {
                pendingReports.put(ownerUuid, report);
            }
        }
    }

    public void saveIfDirty() {
        if (!dirty) {
            return;
        }
        saveNow();
    }

    public void saveNow() {
        if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
            return;
        }

        YamlConfiguration yaml = new YamlConfiguration();
        for (Map.Entry<UUID, OfflineShopReport> entry : pendingReports.entrySet()) {
            OfflineShopReport report = entry.getValue();
            if (report.isEmpty()) {
                continue;
            }
            String path = "reports." + entry.getKey() + ".";
            yaml.set(path + "sales-count", report.salesCount);
            yaml.set(path + "sales-items", report.salesItems);
            yaml.set(path + "sales-revenue", report.salesRevenue);
            yaml.set(path + "purchases-count", report.purchasesCount);
            yaml.set(path + "purchases-items", report.purchasesItems);
            yaml.set(path + "purchases-spent", report.purchasesSpent);
            yaml.set(path + "item-trades-count", report.itemTradesCount);

            int idx = 0;
            for (LowStockEntry low : report.lowStockShops.values()) {
                String lp = path + "low-stock.s" + (idx++) + ".";
                yaml.set(lp + "sign-key", low.signKey());
                yaml.set(lp + "item-name", low.itemName());
                yaml.set(lp + "remaining", low.remaining());
            }
        }

        File temp = new File(plugin.getDataFolder(), "chestshop-reports.yml.tmp");
        try {
            yaml.save(temp);
            try {
                Files.move(temp.toPath(), reportsFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(temp.toPath(), reportsFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            dirty = false;
        } catch (IOException e) {
            plugin.getLogger().severe("Fehler beim Speichern von chestshop-reports.yml: " + e.getMessage());
        }
    }

    /**
     * Erfasst einen abgeschlossenen Trade fuer den Offline-Bericht, falls der Shop-Besitzer offline ist.
     */
    public void recordTrade(PlayerShopTradeEvent event) {
        if (!config.isEnabled() || !config.isOfflineReportEnabled() || event.isAdmin()) {
            return;
        }
        UUID ownerUuid = event.getOwner();
        if (ownerUuid == null) {
            return;
        }
        // Eigener Trade zaehlt nicht
        if (event.getPlayer() != null && ownerUuid.equals(event.getPlayer().getUniqueId())) {
            return;
        }
        // Nur erfassen, wenn Besitzer aktuell offline ist
        Player onlineOwner = Bukkit.getPlayer(ownerUuid);
        if (onlineOwner != null && onlineOwner.isOnline()) {
            return;
        }

        OfflineShopReport report = pendingReports.computeIfAbsent(ownerUuid, k -> new OfflineShopReport());
        int amount = Math.max(1, event.getAmount());
        double price = Math.max(0.0, event.getPrice());
        boolean paysInItems = event.paysInItems();
        TransactionKind kind = event.getKind();

        if (kind == TransactionKind.BUY) {
            // Kunde kauft -> Besitzer verkauft
            report.salesCount++;
            report.salesItems += amount;
            if (paysInItems) {
                report.itemTradesCount++;
            } else {
                report.salesRevenue += price;
            }
        } else if (kind == TransactionKind.SELL) {
            // Kunde verkauft -> Besitzer kauft an
            report.purchasesCount++;
            report.purchasesItems += amount;
            if (paysInItems) {
                report.itemTradesCount++;
            } else {
                report.purchasesSpent += price;
            }
        }
        dirty = true;
    }

    /**
     * Prueft nach einem Verkauf/Rebalance, ob der Gesamtbestand (physisch + Zusatzseiten)
     * unter den konfigurierten Schwellenwert gefallen ist, und warnt den Besitzer (live oder im Offline-Report).
     */
    public void checkLowStock(ChestShopRecord record, int totalStock, @Nullable TransactionKind kind) {
        if (!config.isEnabled() || !config.isLowStockEnabled() || record.isAdminShop()) {
            return;
        }
        // Nur relevant fuer Shops, aus denen Kunden kaufen (BUY / BOTH)
        if (kind != null && kind != TransactionKind.BUY) {
            return;
        }
        String mode = record.getMode();
        if ("SELL".equalsIgnoreCase(mode)) {
            return;
        }

        String signKey = record.getSignKey();
        int threshold = config.getLowStockThreshold();

        if (totalStock > threshold) {
            wasZeroNotified.remove(signKey);
            return;
        }

        UUID ownerUuid = record.getOwnerUuid();
        if (ownerUuid == null) {
            return;
        }

        String itemName = formatItemName(record.getShopItem());
        Player onlineOwner = Bukkit.getPlayer(ownerUuid);

        if (onlineOwner != null && onlineOwner.isOnline()) {
            long now = System.currentTimeMillis();
            long cooldownMs = config.getLowStockCooldownSeconds() * 1000L;
            boolean isEmpty = totalStock <= 0;
            boolean alreadyZeroNotified = Boolean.TRUE.equals(wasZeroNotified.get(signKey));
            Long lastAlert = lowStockCooldowns.get(signKey);

            // Bei Leerstand einmalig sofort warnen (auch wenn Low-Stock-Cooldown noch laeuft)
            boolean allowedByCooldown = lastAlert == null || (now - lastAlert) >= cooldownMs;
            if (!allowedByCooldown && !(isEmpty && !alreadyZeroNotified)) {
                return;
            }

            lowStockCooldowns.put(signKey, now);
            if (isEmpty) {
                wasZeroNotified.put(signKey, true);
            }

            String coords = formatCoordinates(signKey);
            if (isEmpty) {
                onlineOwner.sendMessage(config.formatShopEmptyAlert(itemName, coords));
            } else {
                onlineOwner.sendMessage(config.formatShopLowStockAlert(itemName, totalStock, coords));
            }
        } else if (config.isOfflineReportEnabled()) {
            OfflineShopReport report = pendingReports.computeIfAbsent(ownerUuid, k -> new OfflineShopReport());
            report.lowStockShops.put(signKey, new LowStockEntry(signKey, itemName, Math.max(0, totalStock)));
            dirty = true;
        }
    }

    public void clearShopState(String signKey) {
        lowStockCooldowns.remove(signKey);
        wasZeroNotified.remove(signKey);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!config.isEnabled() || !config.isOfflineReportEnabled()) {
            return;
        }
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (!pendingReports.containsKey(uuid)) {
            return;
        }

        long delay = Math.max(1L, config.getOfflineReportJoinDelayTicks());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) {
                return;
            }
            OfflineShopReport report = pendingReports.remove(uuid);
            if (report == null || report.isEmpty()) {
                return;
            }
            dirty = true;
            saveIfDirty();
            sendOfflineReport(player, report);
        }, delay);
    }

    private void sendOfflineReport(Player player, OfflineShopReport report) {
        String currency = config.getReportCurrencySymbol();
        player.sendMessage(config.formatOfflineReportHeader());

        if (report.salesCount > 0) {
            String revenueFormatted = formatMoney(report.salesRevenue);
            player.sendMessage(config.formatOfflineReportSales(
                    report.salesCount,
                    report.salesItems,
                    revenueFormatted,
                    currency
            ));
        }

        if (report.purchasesCount > 0) {
            String spentFormatted = formatMoney(report.purchasesSpent);
            player.sendMessage(config.formatOfflineReportPurchases(
                    report.purchasesCount,
                    report.purchasesItems,
                    spentFormatted,
                    currency
            ));
        }

        if (report.itemTradesCount > 0 && report.salesRevenue <= 0.0 && report.purchasesSpent <= 0.0) {
            player.sendMessage(config.formatOfflineReportItemTrades(report.itemTradesCount));
        }

        if (!report.lowStockShops.isEmpty()) {
            List<LowStockEntry> sorted = new ArrayList<>(report.lowStockShops.values());
            sorted.sort(Comparator.comparingInt(LowStockEntry::remaining));
            player.sendMessage(config.formatOfflineReportLowStockHeader(sorted.size()));

            int limit = Math.min(3, sorted.size());
            for (int i = 0; i < limit; i++) {
                LowStockEntry entry = sorted.get(i);
                String coords = formatCoordinates(entry.signKey());
                player.sendMessage(config.formatOfflineReportLowStockLine(
                        entry.itemName(),
                        entry.remaining(),
                        coords
                ));
            }
        }
    }

    public static String formatItemName(@Nullable ItemStack item) {
        if (item == null || item.getType().isAir()) {
            return "Item";
        }
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName() && item.getItemMeta().displayName() != null) {
            String plain = PLAIN.serialize(item.getItemMeta().displayName()).trim();
            if (!plain.isEmpty()) {
                return plain;
            }
        }
        String raw = item.getType().name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder sb = new StringBuilder(raw.length());
        boolean capNext = true;
        for (char c : raw.toCharArray()) {
            if (c == ' ') {
                sb.append(c);
                capNext = true;
            } else if (capNext) {
                sb.append(Character.toUpperCase(c));
                capNext = false;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String formatCoordinates(String signKey) {
        Location loc = ChestShopStorageManager.fromLocationKey(signKey);
        if (loc == null || loc.getWorld() == null) {
            String[] parts = signKey.split(";");
            if (parts.length == 4) {
                return parts[0] + " " + parts[1] + ", " + parts[2] + ", " + parts[3];
            }
            return signKey;
        }
        return loc.getWorld().getName() + " " + loc.getBlockX() + ", " + loc.getBlockY() + ", " + loc.getBlockZ();
    }

    private static String formatMoney(double value) {
        double rounded = Math.round(value * 100.0) / 100.0;
        return SellMultiplierConfig.formatCleanNumber(rounded);
    }

    private record LowStockEntry(String signKey, String itemName, int remaining) {
    }

    private static final class OfflineShopReport {
        int salesCount;
        int salesItems;
        double salesRevenue;
        int purchasesCount;
        int purchasesItems;
        double purchasesSpent;
        int itemTradesCount;
        final Map<String, LowStockEntry> lowStockShops = new LinkedHashMap<>();

        boolean isEmpty() {
            return salesCount <= 0
                    && purchasesCount <= 0
                    && itemTradesCount <= 0
                    && lowStockShops.isEmpty();
        }
    }
}
