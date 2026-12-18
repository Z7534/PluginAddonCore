package de.Z7534.pluginAddonCore.spawner.service;

import de.Z7534.pluginAddonCore.spawner.config.StackLimitConfig;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.util.List;
import java.util.Locale;

/**
 * Hochperformante Berechtigungs- und Limit-Ermittlung fuer das Spawner-Stacking.
 */
public final class StackLimitService {

    public static final int UNLIMITED = Integer.MAX_VALUE;

    private final StackLimitConfig config;

    public StackLimitService(StackLimitConfig config) {
        this.config = config;
    }

    /**
     * Prueft, ob der Spieler eine der konfigurierten Bypass-Permissions besitzt.
     */
    public boolean hasBypass(Player player) {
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
     * Ermittelt das effektive Spawner-Stapellimit fuer den Spieler.
     * <p>
     * 1. Besitzt der Spieler eine Bypass-Permission, wird {@link #UNLIMITED} zurueckgegeben.
     * 2. Andernfalls werden alle aktiven ({@code getValue() == true}) Permissions aus
     *    {@link Player#getEffectivePermissions()} auf die konfigurierten Prefixe geprueft
     *    und der hoechste numerische Wert ermittelt.
     * 3. Falls keine gueltige numerische Permission gefunden wird, gilt das konfigurierte
     *    {@code default-limit}.
     */
    public int resolveEffectiveLimit(Player player) {
        if (player == null) {
            return config.getDefaultLimit();
        }

        if (hasBypass(player)) {
            return UNLIMITED;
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

        return maxFound > 0 ? maxFound : config.getDefaultLimit();
    }

    /**
     * Parst einen rein numerischen Suffix ohne Exceptions zu werfen.
     * Ignoriert Suffixe wie {@code bypass}, {@code *} oder Unterknoten sauber.
     *
     * @param suffix der Teil nach dem Permission-Prefix
     * @return der geparste positive Integer oder {@code -1}, falls ungueltig
     */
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
