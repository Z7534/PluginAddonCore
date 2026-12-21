package de.Z7534.pluginAddonCore.chestshop.storage;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextReplacementConfig;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Aktualisiert die angezeigte verfuegbare Item-Anzahl auf dem PhoenixShop-ChestShop-Schild
 * (physische Kiste + alle virtuellen Zusatzseiten), sobald Items im Multi-Page-GUI
 * eingelegt/entnommen oder per Rebalance/Trade verschoben werden.
 */
public final class ChestShopSignUpdater {

    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d[\\d.,]*");
    private static final Pattern PURE_AMOUNT_LINE = Pattern.compile("^\\s*[\\(\\[xX×]?\\s*\\d[\\d.,]*\\s*[xX×\\)\\]]?\\s*$");
    private static final Pattern STOCK_LABEL_PATTERN = Pattern.compile(
            "(?i)(stock|bestand|lager|menge|verf[uü]gbar|available|items?|anzahl|amount|left|[uü]brig|qty)"
    );
    private static final Pattern PRICE_LINE_PATTERN = Pattern.compile("(?i)(^|\\s)[bs]\\s*\\d|\\d\\s*:\\s*\\d|[€$]|\\b(buy|sell|kauf|verkauf)\\b");
    private static final Pattern OUT_OF_STOCK_PATTERN = Pattern.compile("(?i)(out\\s+of\\s+stock|ausverkauft|leer|empty|sold\\s+out)");

    private ChestShopSignUpdater() {
    }

    public static int countTotalAvailableItems(ChestShopRecord record, @Nullable Inventory physicalInv) {
        if (record == null) {
            return 0;
        }
        ItemStack filter = record.getShopItem();
        int total = 0;

        if (physicalInv != null) {
            for (ItemStack item : physicalInv.getContents()) {
                if (item == null || item.getType().isAir() || item.getAmount() <= 0) {
                    continue;
                }
                if (filter == null || item.isSimilar(filter)) {
                    total += item.getAmount();
                }
            }
        }

        for (ItemStack extra : record.getExtraSlots().values()) {
            if (extra == null || extra.getType().isAir() || extra.getAmount() <= 0) {
                continue;
            }
            if (filter == null || extra.isSimilar(filter)) {
                total += extra.getAmount();
            }
        }
        return total;
    }

    public static void updateSign(ChestShopRecord record, @Nullable Inventory physicalInv) {
        if (record == null || record.isAdminShop()) {
            return;
        }
        Location signLoc = ChestShopStorageManager.fromLocationKey(record.getSignKey());
        if (signLoc == null || signLoc.getWorld() == null) {
            return;
        }
        if (!signLoc.getWorld().isChunkLoaded(signLoc.getBlockX() >> 4, signLoc.getBlockZ() >> 4)) {
            return;
        }

        Block block = signLoc.getBlock();
        if (!(block.getState() instanceof Sign)) {
            return;
        }

        // 1. Optional nativen PhoenixShop-Schild-Refresh versuchen (falls Methode existiert)
        tryNativePhoenixShopRefresh(signLoc, block);

        // 2. Schild neu laden und Bestands-Zeile auf Gesamtmenge (physisch + Zusatzseiten) setzen
        if (!(block.getState() instanceof Sign sign)) {
            return;
        }

        int totalStock = countTotalAvailableItems(record, physicalInv);
        if (applyStockToSide(sign.getSide(Side.FRONT), record, totalStock)) {
            sign.update(true, false);
        }
    }

    private static boolean applyStockToSide(SignSide side, ChestShopRecord record, int totalStock) {
        String ownerLower = record.getOwnerName() != null ? record.getOwnerName().toLowerCase(Locale.ROOT) : "";
        String stockText = String.valueOf(totalStock);

        // Pass 1: Eindeutige Stock-Label-Zeile (z. B. "Stock: 64", "Verfügbar: 128", "Items: 0")
        for (int i = 0; i < 4; i++) {
            Component lineComp = side.line(i);
            String plain = PLAIN.serialize(lineComp).trim();
            if (plain.isEmpty() || isOwnerLine(i, plain, ownerLower) || isPriceLine(plain)) {
                continue;
            }
            if (STOCK_LABEL_PATTERN.matcher(plain).find()) {
                if (NUMBER_PATTERN.matcher(plain).find()) {
                    Component updated = replaceFirstNumber(lineComp, stockText);
                    if (!updated.equals(lineComp)) {
                        side.line(i, updated);
                        return true;
                    }
                    return false;
                }
                if (OUT_OF_STOCK_PATTERN.matcher(plain).find() && totalStock > 0) {
                    Component updated = lineComp.replaceText(TextReplacementConfig.builder()
                            .match(OUT_OF_STOCK_PATTERN)
                            .replacement(stockText)
                            .once()
                            .build());
                    if (!updated.equals(lineComp)) {
                        side.line(i, updated);
                        return true;
                    }
                }
            }
        }

        // Pass 2: Reine Mengen-Zeile (z. B. "64", "x64", "(64)", "[64]")
        for (int i = 1; i < 4; i++) {
            Component lineComp = side.line(i);
            String plain = PLAIN.serialize(lineComp).trim();
            if (plain.isEmpty() || isOwnerLine(i, plain, ownerLower) || isPriceLine(plain)) {
                continue;
            }
            if (PURE_AMOUNT_LINE.matcher(plain).matches()) {
                Component updated = replaceFirstNumber(lineComp, stockText);
                if (!updated.equals(lineComp)) {
                    side.line(i, updated);
                    return true;
                }
                return false;
            }
        }

        // Pass 3: Out-of-Stock-Zeile ohne Label ersetzen, wenn wieder Items vorhanden sind
        if (totalStock > 0) {
            for (int i = 1; i < 4; i++) {
                Component lineComp = side.line(i);
                String plain = PLAIN.serialize(lineComp).trim();
                if (OUT_OF_STOCK_PATTERN.matcher(plain).find()) {
                    Component updated = lineComp.replaceText(TextReplacementConfig.builder()
                            .match(OUT_OF_STOCK_PATTERN)
                            .replacement(stockText)
                            .once()
                            .build());
                    if (!updated.equals(lineComp)) {
                        side.line(i, updated);
                        return true;
                    }
                }
            }
        }

        return false;
    }

    private static Component replaceFirstNumber(Component line, String replacement) {
        return line.replaceText(TextReplacementConfig.builder()
                .match(NUMBER_PATTERN)
                .replacement(replacement)
                .once()
                .build());
    }

    private static boolean isOwnerLine(int index, String plain, String ownerLower) {
        if (index == 0) {
            return true;
        }
        return !ownerLower.isEmpty() && plain.toLowerCase(Locale.ROOT).equals(ownerLower);
    }

    private static boolean isPriceLine(String plain) {
        return PRICE_LINE_PATTERN.matcher(plain).find();
    }

    private static void tryNativePhoenixShopRefresh(Location signLoc, Block signBlock) {
        try {
            Plugin phoenix = Bukkit.getPluginManager().getPlugin("PhoenixShop");
            if (phoenix == null || !phoenix.isEnabled()) {
                return;
            }
            for (Method m : phoenix.getClass().getMethods()) {
                if (m.getParameterCount() == 0 && m.getName().toLowerCase(Locale.ROOT).contains("playershop")) {
                    Object manager = m.invoke(phoenix);
                    if (manager == null) {
                        continue;
                    }
                    if (invokeUpdateOnManager(manager, signLoc, signBlock)) {
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean invokeUpdateOnManager(Object manager, Location signLoc, Block signBlock) {
        for (Method m : manager.getClass().getMethods()) {
            String lower = m.getName().toLowerCase(Locale.ROOT);
            if (!(lower.contains("update") || lower.contains("refresh")) || !lower.contains("sign")) {
                continue;
            }
            Class<?>[] params = m.getParameterTypes();
            if (params.length != 1) {
                continue;
            }
            try {
                if (params[0].isAssignableFrom(Location.class)) {
                    m.invoke(manager, signLoc);
                    return true;
                }
                if (params[0].isAssignableFrom(Block.class)) {
                    m.invoke(manager, signBlock);
                    return true;
                }
                if (params[0].isAssignableFrom(Sign.class) && signBlock.getState() instanceof Sign s) {
                    m.invoke(manager, s);
                    return true;
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }
}
