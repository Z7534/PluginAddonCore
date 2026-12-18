package de.Z7534.pluginAddonCore.spawner.gui;

import org.bukkit.Bukkit;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Method;

/**
 * Gecachte Reflection-Bruecke zu SmartSpawners internen GUI-Holdern und Preisdaten
 * ({@code SpawnerMenuHolder}, {@code StoragePageHolder}, {@code SpawnerSellConfirmHolder}),
 * damit der Live-Verkaufswert exakt wie in SmartSpawner ausgelesen und formatiert werden kann.
 */
public final class SmartSpawnerPriceBridge {

    private static final String MAIN_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.main.SpawnerMenuHolder";
    private static final String STORAGE_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.storage.StoragePageHolder";
    private static final String SELL_CONFIRM_HOLDER_CLASS = "github.nighter.smartspawner.spawner.gui.sell.SpawnerSellConfirmHolder";

    private static volatile boolean initialized = false;
    private static Method mainGetSpawnerData;
    private static Method storageGetSpawnerData;
    private static Method sellConfirmGetSpawnerData;
    private static Method getAccumulatedSellValueMethod;

    private static volatile Object languageManagerInstance;
    private static volatile Method formatNumberMethod;

    private SmartSpawnerPriceBridge() {
    }

    public static boolean isSmartSpawnerPriceGui(@Nullable InventoryHolder holder) {
        if (holder == null) {
            return false;
        }
        String name = holder.getClass().getName();
        return MAIN_HOLDER_CLASS.equals(name)
                || STORAGE_HOLDER_CLASS.equals(name)
                || SELL_CONFIRM_HOLDER_CLASS.equals(name);
    }

    public static @Nullable Object extractSpawnerData(@Nullable InventoryHolder holder) {
        if (!isSmartSpawnerPriceGui(holder)) {
            return null;
        }
        ensureInitialized(holder.getClass().getClassLoader());
        String name = holder.getClass().getName();
        try {
            Method getter = switch (name) {
                case MAIN_HOLDER_CLASS -> mainGetSpawnerData;
                case STORAGE_HOLDER_CLASS -> storageGetSpawnerData;
                case SELL_CONFIRM_HOLDER_CLASS -> sellConfirmGetSpawnerData;
                default -> null;
            };
            return getter != null ? getter.invoke(holder) : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Liest den aktuellen kumulierten Verkaufswert direkt aus {@code SpawnerData}.
     * Gibt {@link Double#NaN} zurueck, falls das Auslesen nicht moeglich ist.
     */
    public static double getLiveAccumulatedSellValue(@Nullable Object spawnerData) {
        if (spawnerData == null || getAccumulatedSellValueMethod == null) {
            return Double.NaN;
        }
        try {
            Object val = getAccumulatedSellValueMethod.invoke(spawnerData);
            if (val instanceof Number number) {
                double d = number.doubleValue();
                return Double.isFinite(d) && d >= 0.0 ? d : Double.NaN;
            }
        } catch (Throwable ignored) {
        }
        return Double.NaN;
    }

    /**
     * Formatiert eine Zahl exakt nach SmartSpawners {@code LanguageManager#formatNumber(double)}
     * (z. B. {@code 24.9M}, {@code 12.5K}) mit identischem Fallback.
     */
    public static String formatNumber(double number) {
        if (!Double.isFinite(number) || number <= 0.0) {
            return "0";
        }
        Object lm = languageManagerInstance;
        Method fmt = formatNumberMethod;
        if (lm != null && fmt != null) {
            try {
                Object result = fmt.invoke(lm, number);
                if (result instanceof String s && !s.isBlank()) {
                    return s;
                }
            } catch (Throwable ignored) {
            }
        }
        return formatCompactFallback(number);
    }

    public static String formatCompactFallback(double number) {
        if (!Double.isFinite(number) || number <= 0.0) {
            return "0";
        }
        if (number >= 1_000_000_000_000.0) {
            double value = Math.round(number / 1_000_000_000_000.0 * 10.0) / 10.0;
            return formatOneDecimal(value) + "T";
        }
        if (number >= 1_000_000_000.0) {
            double value = Math.round(number / 1_000_000_000.0 * 10.0) / 10.0;
            return formatOneDecimal(value) + "B";
        }
        if (number >= 1_000_000.0) {
            double value = Math.round(number / 1_000_000.0 * 10.0) / 10.0;
            return formatOneDecimal(value) + "M";
        }
        if (number >= 1_000.0) {
            double value = Math.round(number / 1_000.0 * 10.0) / 10.0;
            return formatOneDecimal(value) + "K";
        }
        double value = Math.round(number * 10.0) / 10.0;
        return formatOneDecimal(value);
    }

    private static String formatOneDecimal(double value) {
        if (value == Math.floor(value) && value < Long.MAX_VALUE) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    private static void ensureInitialized(ClassLoader classLoader) {
        if (initialized) {
            return;
        }
        synchronized (SmartSpawnerPriceBridge.class) {
            if (initialized) {
                return;
            }
            try {
                Class<?> mainCls = Class.forName(MAIN_HOLDER_CLASS, false, classLoader);
                mainGetSpawnerData = mainCls.getMethod("getSpawnerData");
            } catch (Throwable ignored) {
            }
            try {
                Class<?> storageCls = Class.forName(STORAGE_HOLDER_CLASS, false, classLoader);
                storageGetSpawnerData = storageCls.getMethod("getSpawnerData");
            } catch (Throwable ignored) {
            }
            try {
                Class<?> sellConfirmCls = Class.forName(SELL_CONFIRM_HOLDER_CLASS, false, classLoader);
                sellConfirmGetSpawnerData = sellConfirmCls.getMethod("getSpawnerData");
            } catch (Throwable ignored) {
            }
            try {
                Class<?> spawnerDataCls = Class.forName(
                        "github.nighter.smartspawner.spawner.properties.SpawnerData", false, classLoader);
                getAccumulatedSellValueMethod = spawnerDataCls.getMethod("getAccumulatedSellValue");
            } catch (Throwable ignored) {
            }
            try {
                Plugin smartSpawnerPlugin = Bukkit.getPluginManager().getPlugin("SmartSpawner");
                if (smartSpawnerPlugin != null) {
                    Method getLangMgr = smartSpawnerPlugin.getClass().getMethod("getLanguageManager");
                    Object lm = getLangMgr.invoke(smartSpawnerPlugin);
                    if (lm != null) {
                        formatNumberMethod = lm.getClass().getMethod("formatNumber", double.class);
                        languageManagerInstance = lm;
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                initialized = true;
            }
        }
    }
}
