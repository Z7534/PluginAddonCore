package de.Z7534.pluginAddonCore.spawner.service;

import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;

/**
 * Ermittelt den individuellen Spawner-Verkaufsmultiplikator eines Spielers
 * anhand von Permissions wie {@code pluginaddoncore.spawner.multi.2} oder {@code pluginaddoncore.spawner.multi.0.5}.
 */
public final class SellMultiplierService {

    private static final int MAX_SUFFIX_LENGTH = 16;

    private final SellMultiplierConfig config;
    private volatile GlobalSellBoostManager globalBoostManager;

    public SellMultiplierService(SellMultiplierConfig config) {
        this.config = config;
    }

    public void setGlobalBoostManager(GlobalSellBoostManager globalBoostManager) {
        this.globalBoostManager = globalBoostManager;
    }

    public double getActiveGlobalBoostMultiplier() {
        GlobalSellBoostManager mgr = this.globalBoostManager;
        return mgr != null ? mgr.getActiveMultiplier() : 1.0;
    }

    /**
     * Ermittelt den reinen Permission-Multiplikator des Spielers.
     * <p>
     * Besitzt der Spieler eine oder mehrere gueltige numerische Multiplikator-Permissions
     * (z. B. {@code pluginaddoncore.spawner.multi.0.5} oder {@code pluginaddoncore.spawner.multi.2}),
     * wird der hoechste gefundene Wert zurueckgegeben — auch wenn dieser kleiner als {@code 1.0} ist.
     * Existiert keine solche Permission, gilt {@code default-multiplier} aus der Config.
     */
    public double resolvePermissionMultiplier(Player player) {
        if (player == null) {
            return config.getDefaultMultiplier();
        }

        List<String> prefixes = config.getPermissionPrefixes();
        boolean foundAny = false;
        double maxFound = 0.0;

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
                    double parsed = parseNonNegativeMultiplierSafe(suffix);
                    if (parsed >= 0.0) {
                        if (!foundAny || parsed > maxFound) {
                            maxFound = parsed;
                            foundAny = true;
                        }
                    }
                    break;
                }
            }
        }

        return foundAny ? maxFound : config.getDefaultMultiplier();
    }

    /**
     * Ermittelt den effektiven Gesamt-Multiplikator ({@code base-multiplier * permissionMultiplier * globalBoost}).
     */
    public double resolveEffectiveMultiplier(Player player) {
        double base = config.getBaseMultiplier();
        double permMulti = resolvePermissionMultiplier(player);
        double globalBoost = getActiveGlobalBoostMultiplier();
        double effective = BigDecimal.valueOf(base)
                .multiply(BigDecimal.valueOf(permMulti))
                .multiply(BigDecimal.valueOf(globalBoost))
                .doubleValue();
        if (!Double.isFinite(effective) || effective < 0.0) {
            return 1.0;
        }
        return effective;
    }

    /**
     * Berechnet den finalen Verkaufswert aus dem SmartSpawner-Betrag und dem effektiven Multiplikator.
     */
    public double calculateFinalAmount(double originalAmount, double multiplier) {
        if (!Double.isFinite(originalAmount) || originalAmount <= 0.0) {
            return Math.max(0.0, Double.isFinite(originalAmount) ? originalAmount : 0.0);
        }
        if (!Double.isFinite(multiplier) || multiplier < 0.0) {
            return originalAmount;
        }
        if (multiplier == 0.0) {
            return 0.0;
        }

        BigDecimal result = BigDecimal.valueOf(originalAmount)
                .multiply(BigDecimal.valueOf(multiplier));

        int roundDecimals = config.getRoundDecimals();
        if (roundDecimals >= 0) {
            result = result.setScale(roundDecimals, RoundingMode.HALF_UP);
        }

        double finalValue = result.doubleValue();
        if (!Double.isFinite(finalValue) || finalValue < 0.0) {
            return originalAmount;
        }
        return finalValue;
    }

    /**
     * Parst einen nicht-negativen Dezimal-Suffix (z. B. {@code 2}, {@code 0.5}, {@code 1.25}, {@code 0_5}, {@code 0,5})
     * ohne Exceptions zu werfen. Ignoriert Wildcards ({@code *}), Text-Knoten oder ungueltige Formate sauber.
     *
     * @param suffix der Teil nach dem Permission-Prefix
     * @return der geparste Multiplikator {@code >= 0.0} oder {@code -1.0}, falls ungueltig
     */
    static double parseNonNegativeMultiplierSafe(String suffix) {
        if (suffix == null) {
            return -1.0;
        }
        int len = suffix.length();
        if (len == 0 || len > MAX_SUFFIX_LENGTH) {
            return -1.0;
        }

        StringBuilder normalized = new StringBuilder(len);
        boolean seenDecimalPoint = false;
        boolean seenDigit = false;

        for (int i = 0; i < len; i++) {
            char c = suffix.charAt(i);
            if (c >= '0' && c <= '9') {
                normalized.append(c);
                seenDigit = true;
            } else if ((c == '.' || c == ',' || c == '_') && !seenDecimalPoint) {
                // Fuehrender oder abschliessender Dezimalpunkt ohne Ziffer davor/danach vermeiden
                if (i == 0 || i == len - 1) {
                    return -1.0;
                }
                normalized.append('.');
                seenDecimalPoint = true;
            } else {
                return -1.0;
            }
        }

        if (!seenDigit) {
            return -1.0;
        }

        try {
            double value = Double.parseDouble(normalized.toString());
            if (!Double.isFinite(value) || value < 0.0) {
                return -1.0;
            }
            return value;
        } catch (NumberFormatException ignored) {
            return -1.0;
        }
    }
}
