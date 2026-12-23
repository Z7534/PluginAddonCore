package de.Z7534.pluginAddonCore.spawner.service;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.gui.SellPriceGuiTrackingListener;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Verwaltet einen temporaeren globalen SmartSpawner-Sell-Booster, der auf alle Spieler
 * angewendet wird und live in geoeffneten SmartSpawner-GUIs sichtbar ist.
 */
public final class GlobalSellBoostManager {

    private static final Pattern DURATION_TOKEN = Pattern.compile("(\\d+)([dhms])");

    private final PluginAddonCore plugin;
    private final SellMultiplierConfig config;

    private volatile double activeMultiplier = 1.0;
    private volatile long expiresAtMillis = 0L;
    private volatile @Nullable String startedBy = null;
    private @Nullable BukkitTask expiryTask = null;

    public GlobalSellBoostManager(PluginAddonCore plugin, SellMultiplierConfig config) {
        this.plugin = plugin;
        this.config = config;
    }

    public boolean isBoostActive() {
        if (expiresAtMillis <= 0L || activeMultiplier == 1.0) {
            return false;
        }
        if (System.currentTimeMillis() >= expiresAtMillis) {
            expireSilentlyIfNeeded();
            return false;
        }
        return true;
    }

    public double getActiveMultiplier() {
        if (!config.isGlobalBoostEnabled()) {
            return 1.0;
        }
        return isBoostActive() ? activeMultiplier : 1.0;
    }

    public long getRemainingMillis() {
        if (!isBoostActive()) {
            return 0L;
        }
        return Math.max(0L, expiresAtMillis - System.currentTimeMillis());
    }

    public @Nullable String getStartedBy() {
        return isBoostActive() ? startedBy : null;
    }

    public synchronized void startBoost(double multiplier, long durationMillis, String starterName) {
        cancelTask();

        this.activeMultiplier = multiplier;
        this.expiresAtMillis = System.currentTimeMillis() + durationMillis;
        this.startedBy = starterName;

        long delayTicks = Math.max(1L, (durationMillis + 49L) / 50L);
        this.expiryTask = Bukkit.getScheduler().runTaskLater(plugin, () -> stopBoost(true), delayTicks);

        refreshOpenGuis();

        if (config.isGlobalBoostBroadcastStart()) {
            Component msg = config.formatBoostStarted(multiplier, formatDuration(durationMillis), starterName);
            Bukkit.broadcast(msg);
        }
    }

    public synchronized boolean stopBoost(boolean expired) {
        boolean wasActive = expiresAtMillis > 0L && activeMultiplier != 1.0;
        cancelTask();

        double previousMultiplier = this.activeMultiplier;
        this.activeMultiplier = 1.0;
        this.expiresAtMillis = 0L;
        this.startedBy = null;

        if (!wasActive) {
            return false;
        }

        refreshOpenGuis();

        if (expired && config.isGlobalBoostBroadcastEnd()) {
            Bukkit.broadcast(config.formatBoostEnded(previousMultiplier));
        } else if (!expired && config.isGlobalBoostBroadcastEnd()) {
            Bukkit.broadcast(config.formatBoostStopped(previousMultiplier));
        }
        return true;
    }

    public synchronized void shutdown() {
        cancelTask();
        this.activeMultiplier = 1.0;
        this.expiresAtMillis = 0L;
        this.startedBy = null;
    }

    private synchronized void expireSilentlyIfNeeded() {
        if (expiresAtMillis > 0L && System.currentTimeMillis() >= expiresAtMillis) {
            cancelTask();
            this.activeMultiplier = 1.0;
            this.expiresAtMillis = 0L;
            this.startedBy = null;
        }
    }

    private void cancelTask() {
        if (this.expiryTask != null) {
            this.expiryTask.cancel();
            this.expiryTask = null;
        }
    }

    private void refreshOpenGuis() {
        if (!plugin.isEnabled()) {
            return;
        }
        SellPriceGuiTrackingListener tracker = plugin.getSellPriceGuiTrackingListener();
        if (tracker != null) {
            tracker.refreshActiveSessionsOnReload();
        }
    }

    /**
     * Parst eine Dauer wie {@code 30m}, {@code 2h}, {@code 1h30m}, {@code 45s}, {@code 1d}.
     *
     * @return Dauer in Millisekunden oder {@code -1L} bei ungueltigem Format
     */
    public static long parseDurationMillis(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return -1L;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        Matcher matcher = DURATION_TOKEN.matcher(normalized);
        long totalMillis = 0L;
        int matchedLength = 0;

        while (matcher.find()) {
            if (matcher.start() != matchedLength) {
                return -1L;
            }
            matchedLength = matcher.end();
            long value;
            try {
                value = Long.parseLong(matcher.group(1));
            } catch (NumberFormatException e) {
                return -1L;
            }
            if (value <= 0L) {
                return -1L;
            }
            long unitMillis = switch (matcher.group(2)) {
                case "d" -> 86_400_000L;
                case "h" -> 3_600_000L;
                case "m" -> 60_000L;
                case "s" -> 1_000L;
                default -> -1L;
            };
            if (unitMillis <= 0L || value > Long.MAX_VALUE / unitMillis) {
                return -1L;
            }
            long part = value * unitMillis;
            if (totalMillis > Long.MAX_VALUE - part) {
                return -1L;
            }
            totalMillis += part;
        }

        if (matchedLength != normalized.length() || totalMillis <= 0L) {
            return -1L;
        }
        return totalMillis;
    }

    public static String formatDuration(long millis) {
        long totalSeconds = Math.max(1L, (millis + 999L) / 1000L);
        long days = totalSeconds / 86_400L;
        long hours = (totalSeconds % 86_400L) / 3_600L;
        long minutes = (totalSeconds % 3_600L) / 60L;
        long seconds = totalSeconds % 60L;

        StringBuilder sb = new StringBuilder();
        if (days > 0) sb.append(days).append("d ");
        if (hours > 0) sb.append(hours).append("h ");
        if (minutes > 0) sb.append(minutes).append("m ");
        if (seconds > 0 && days == 0 && hours == 0) sb.append(seconds).append("s");
        String result = sb.toString().trim();
        return result.isEmpty() ? "1s" : result;
    }
}
