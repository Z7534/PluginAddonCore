package de.Z7534.pluginAddonCore.chestshop.config;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest den aktiven Chat-Prefix direkt aus PhoenixShops eigener Konfiguration/Sprachdatei
 * ({@code plugins/PhoenixShop/translations/translations.<lang>.yml -> <lang>.plugin-prefix})
 * und erkennt Aenderungen automatisch zur Laufzeit anhand der Datei-Zeitstempel.
 */
public final class PhoenixShopPrefixProvider {

    private static final long RECHECK_INTERVAL_MS = 2_000L;
    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();
    private static final LegacyComponentSerializer LEGACY_AMPERSAND = LegacyComponentSerializer.builder()
            .character('&')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();
    private static final LegacyComponentSerializer LEGACY_SECTION = LegacyComponentSerializer.builder()
            .character('§')
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private static final Pattern MINI_MESSAGE_TAG = Pattern.compile("<[a-zA-Z#/!][^>]*>");
    private static final Pattern AMPERSAND_HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern LEGACY_CODE = Pattern.compile("[&§][0-9a-fA-Fk-oK-OrRxX#]");

    private final PluginAddonCore plugin;

    private volatile String fallbackPrefixRaw = "&#7852A9&lPhoenixShop &8» &7";
    private volatile boolean usePhoenixShopPrefix = true;

    private volatile long lastCheckMs = 0L;
    private volatile long cachedConfigMtime = Long.MIN_VALUE;
    private volatile long cachedSettingsMtime = Long.MIN_VALUE;
    private volatile long cachedTranslationMtime = Long.MIN_VALUE;
    private volatile String cachedTranslationPath = "";
    private volatile Component cachedPrefixComponent = Component.empty();
    private volatile boolean hasCachedPrefix = false;

    public PhoenixShopPrefixProvider(PluginAddonCore plugin) {
        this.plugin = plugin;
    }

    public void configure(boolean usePhoenixShopPrefix, String fallbackPrefixRaw) {
        this.usePhoenixShopPrefix = usePhoenixShopPrefix;
        this.fallbackPrefixRaw = fallbackPrefixRaw != null ? fallbackPrefixRaw : "";
        invalidate();
    }

    public void invalidate() {
        this.lastCheckMs = 0L;
        this.hasCachedPrefix = false;
    }

    /**
     * Liefert den aktuellen PhoenixShop-Prefix als Adventure-{@link Component}.
     * Erkennt Aenderungen in PhoenixShops {@code config.yml}, {@code settings.yml} oder
     * {@code translations/translations.<lang>.yml} automatisch.
     */
    public Component getPrefix() {
        if (!usePhoenixShopPrefix) {
            return parseFormattedText(fallbackPrefixRaw);
        }

        long now = System.currentTimeMillis();
        if (hasCachedPrefix && (now - lastCheckMs) < RECHECK_INTERVAL_MS) {
            return cachedPrefixComponent;
        }

        synchronized (this) {
            now = System.currentTimeMillis();
            if (hasCachedPrefix && (now - lastCheckMs) < RECHECK_INTERVAL_MS) {
                return cachedPrefixComponent;
            }
            lastCheckMs = now;

            File phoenixDir = resolvePhoenixShopDataFolder();
            if (phoenixDir == null || !phoenixDir.isDirectory()) {
                cachedPrefixComponent = parseFormattedText(fallbackPrefixRaw);
                hasCachedPrefix = true;
                return cachedPrefixComponent;
            }

            File configFile = new File(phoenixDir, "config.yml");
            File settingsFile = new File(phoenixDir, "settings.yml");
            long cfgMtime = configFile.isFile() ? configFile.lastModified() : -1L;
            long setMtime = settingsFile.isFile() ? settingsFile.lastModified() : -1L;

            String lang = resolveActiveLanguage(configFile, settingsFile);
            File translationFile = resolveTranslationFile(phoenixDir, lang);
            String transPath = translationFile != null ? translationFile.getAbsolutePath() : "";
            long transMtime = (translationFile != null && translationFile.isFile()) ? translationFile.lastModified() : -1L;

            if (hasCachedPrefix
                    && cfgMtime == cachedConfigMtime
                    && setMtime == cachedSettingsMtime
                    && transMtime == cachedTranslationMtime
                    && transPath.equals(cachedTranslationPath)) {
                return cachedPrefixComponent;
            }

            String rawPrefix = readPrefixFromTranslationFile(translationFile, lang);
            if (rawPrefix == null) {
                rawPrefix = fallbackPrefixRaw;
            }

            cachedConfigMtime = cfgMtime;
            cachedSettingsMtime = setMtime;
            cachedTranslationMtime = transMtime;
            cachedTranslationPath = transPath;
            cachedPrefixComponent = parseFormattedText(rawPrefix);
            hasCachedPrefix = true;
            return cachedPrefixComponent;
        }
    }

    private File resolvePhoenixShopDataFolder() {
        Plugin phoenix = Bukkit.getPluginManager().getPlugin("PhoenixShop");
        if (phoenix != null) {
            return phoenix.getDataFolder();
        }
        File pluginsDir = plugin.getDataFolder().getParentFile();
        if (pluginsDir != null) {
            File candidate = new File(pluginsDir, "PhoenixShop");
            if (candidate.isDirectory()) {
                return candidate;
            }
        }
        return null;
    }

    private static String resolveActiveLanguage(File configFile, File settingsFile) {
        String lang = readLanguageKey(configFile);
        if (lang == null || lang.isBlank()) {
            lang = readLanguageKey(settingsFile);
        }
        if (lang == null || lang.isBlank()) {
            return "en";
        }
        return lang.trim().toLowerCase(Locale.ROOT);
    }

    private static String readLanguageKey(File file) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
            String direct = yaml.getString("language");
            if (direct != null && !direct.isBlank()) {
                return direct;
            }
            String nested = yaml.getString("settings.language");
            if (nested != null && !nested.isBlank()) {
                return nested;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static File resolveTranslationFile(File phoenixDir, String lang) {
        File translationsDir = new File(phoenixDir, "translations");
        if (!translationsDir.isDirectory()) {
            return null;
        }

        File exact = new File(translationsDir, "translations." + lang + ".yml");
        if (exact.isFile()) {
            return exact;
        }

        File fallbackEn = new File(translationsDir, "translations.en.yml");
        if (fallbackEn.isFile()) {
            return fallbackEn;
        }

        File[] files = translationsDir.listFiles((dir, name) ->
                name.toLowerCase(Locale.ROOT).startsWith("translations.")
                        && name.toLowerCase(Locale.ROOT).endsWith(".yml"));
        if (files != null && files.length > 0) {
            return files[0];
        }
        return null;
    }

    private static String readPrefixFromTranslationFile(File translationFile, String lang) {
        if (translationFile == null || !translationFile.isFile()) {
            return null;
        }
        try {
            YamlConfiguration yaml = YamlConfiguration.loadConfiguration(translationFile);

            // 1. Standard-PhoenixShop-Struktur: <lang>.plugin-prefix (z. B. en.plugin-prefix)
            if (lang != null && !lang.isBlank() && yaml.contains(lang + ".plugin-prefix")) {
                return yaml.getString(lang + ".plugin-prefix", "");
            }

            // 2. Direkter Schluessel auf oberster Ebene
            if (yaml.contains("plugin-prefix")) {
                return yaml.getString("plugin-prefix", "");
            }

            // 3. Fallback: Erster Top-Level-Sprachabschnitt mit plugin-prefix
            for (String key : yaml.getKeys(false)) {
                ConfigurationSection section = yaml.getConfigurationSection(key);
                if (section != null && section.contains("plugin-prefix")) {
                    return section.getString("plugin-prefix", "");
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * Parst sowohl Legacy-Farbcodes ({@code &#RRGGBB}, {@code &a}, {@code §a}) als auch
     * MiniMessage-Tags ({@code <#RRGGBB>}, {@code <bold>}) verlustfrei in eine Adventure-Komponente.
     */
    public static Component parseFormattedText(String raw) {
        if (raw == null || raw.isEmpty()) {
            return Component.empty();
        }

        boolean hasMiniMessage = MINI_MESSAGE_TAG.matcher(raw).find();
        boolean hasLegacy = LEGACY_CODE.matcher(raw).find();

        if (hasMiniMessage && !hasLegacy) {
            return MINI_MESSAGE.deserialize(raw);
        }
        if (hasLegacy && !hasMiniMessage) {
            if (raw.indexOf('§') >= 0 && raw.indexOf('&') < 0) {
                return LEGACY_SECTION.deserialize(raw);
            }
            String normalized = raw.replace('§', '&');
            return LEGACY_AMPERSAND.deserialize(normalized);
        }
        if (hasMiniMessage) {
            // Gemischter String (z. B. Legacy-Codes + MiniMessage-Tags): Legacy in MiniMessage konvertieren
            String converted = convertLegacyToMiniMessage(raw.replace('§', '&'));
            return MINI_MESSAGE.deserialize(converted);
        }
        return Component.text(raw);
    }

    private static String convertLegacyToMiniMessage(String input) {
        Matcher hexMatcher = AMPERSAND_HEX.matcher(input);
        StringBuilder sb = new StringBuilder(input.length() + 16);
        while (hexMatcher.find()) {
            hexMatcher.appendReplacement(sb, "<#" + hexMatcher.group(1) + ">");
        }
        hexMatcher.appendTail(sb);

        String text = sb.toString();
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&' && i + 1 < text.length()) {
                String tag = legacyCharToMiniMessageTag(Character.toLowerCase(text.charAt(i + 1)));
                if (tag != null) {
                    out.append(tag);
                    i++;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }

    private static String legacyCharToMiniMessageTag(char code) {
        return switch (code) {
            case '0' -> "<black>";
            case '1' -> "<dark_blue>";
            case '2' -> "<dark_green>";
            case '3' -> "<dark_aqua>";
            case '4' -> "<dark_red>";
            case '5' -> "<dark_purple>";
            case '6' -> "<gold>";
            case '7' -> "<gray>";
            case '8' -> "<dark_gray>";
            case '9' -> "<blue>";
            case 'a' -> "<green>";
            case 'b' -> "<aqua>";
            case 'c' -> "<red>";
            case 'd' -> "<light_purple>";
            case 'e' -> "<yellow>";
            case 'f' -> "<white>";
            case 'k' -> "<obfuscated>";
            case 'l' -> "<bold>";
            case 'm' -> "<strikethrough>";
            case 'n' -> "<underlined>";
            case 'o' -> "<italic>";
            case 'r' -> "<reset>";
            default -> null;
        };
    }
}
