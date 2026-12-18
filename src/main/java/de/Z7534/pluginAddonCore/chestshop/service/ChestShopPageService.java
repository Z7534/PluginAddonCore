package de.Z7534.pluginAddonCore.chestshop.service;

import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Ermittelt anhand von Spieler-Permissions (z. B. {@code pluginaddoncore.chestshop.pages.5}),
 * wie viele Lager-Seiten ein Spieler in seinen PhoenixShop-ChestShops nutzen darf.
 */
public final class ChestShopPageService {

    private final ChestShopStorageConfig config;

    public ChestShopPageService(ChestShopStorageConfig config) {
        this.config = config;
    }

    public boolean hasBypass(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        for (String bypassPerm : config.getBypassPermissions()) {
            if (player.hasPermission(bypassPerm)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Ermittelt die erlaubte Seitenanzahl fuer einen Online-Spieler.
     * <p>
     * 1. Bypass-Permission liefert {@code max-pages}.
     * 2. Hoechste numerische Permission aus den konfigurierten Prefixen gewinnt (gekappt auf {@code max-pages}).
     * 3. Ohne passende Permission gilt {@code default-pages}.
     */
    public int resolveAllowedPages(@Nullable Player player) {
        int hardCap = config.getMaxPages();
        if (player == null) {
            return Math.min(config.getDefaultPages(), hardCap);
        }

        if (hasBypass(player)) {
            return hardCap;
        }

        List<String> prefixes = config.getPermissionPrefixes();
        int maxFound = -1;

        for (PermissionAttachmentInfo info : player.getEffectivePermissions()) {
            if (info == null || !info.getValue()) {
                continue;
            }

            String perm = info.getPermission();
            if (perm == null || perm.isEmpty()) {
                continue;
            }

            String lowerPerm = perm.toLowerCase(Locale.ROOT);
            for (String prefix : prefixes) {
                if (lowerPerm.startsWith(prefix)) {
                    String suffix = lowerPerm.substring(prefix.length());
                    int parsed = parsePositiveIntSafe(suffix);
                    if (parsed > maxFound) {
                        maxFound = parsed;
                    }
                    break;
                }
            }
        }

        int resolved = maxFound > 0 ? maxFound : config.getDefaultPages();
        return Math.max(1, Math.min(resolved, hardCap));
    }

    /**
     * Ermittelt die erlaubten Seiten fuer einen Shop-Datensatz.
     * Ist der Besitzer online, wird der Wert live aktualisiert und im Datensatz gecacht;
     * ist der Besitzer offline, greift der zuletzt gecachte Wert (bzw. {@code default-pages}).
     */
    public int resolveAllowedPagesForShop(ChestShopRecord record) {
        int hardCap = config.getMaxPages();
        UUID ownerUuid = record.getOwnerUuid();
        if (ownerUuid != null) {
            Player onlineOwner = Bukkit.getPlayer(ownerUuid);
            if (onlineOwner != null && onlineOwner.isOnline()) {
                int live = resolveAllowedPages(onlineOwner);
                record.setCachedMaxPages(live);
                return live;
            }
        }

        int cached = record.getCachedMaxPages();
        int fallback = cached > 0 ? cached : config.getDefaultPages();
        return Math.max(1, Math.min(fallback, hardCap));
    }

    private static int parsePositiveIntSafe(String suffix) {
        if (suffix == null) {
            return -1;
        }
        int len = suffix.length();
        if (len == 0 || len > 10) {
            return -1;
        }

        long acc = 0L;
        for (int i = 0; i < len; i++) {
            char c = suffix.charAt(i);
            if (c < '0' || c > '9') {
                return -1;
            }
            acc = (acc * 10L) + (c - '0');
            if (acc > Integer.MAX_VALUE) {
                return Integer.MAX_VALUE;
            }
        }

        return acc > 0L ? (int) acc : -1;
    }
}
