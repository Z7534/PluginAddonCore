package de.Z7534.pluginAddonCore.spawner.config;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.List;
import java.util.Locale;

/**
 * Verwaltet die Konfiguration des Spawner-Stack-Limit-Moduls.
 */
public final class StackLimitConfig {

    private static final MiniMessage MINI_MESSAGE = MiniMessage.miniMessage();

    private final PluginAddonCore plugin;

    private boolean enabled;
    private int defaultLimit;
    private long cooldownMs;
    private List<String> permissionPrefixes;
    private List<String> bypassPermissions;

    private String limitReachedRaw;
    private String partialBlockedRaw;
    private String reloadSuccessRaw;
    private String noPermissionRaw;

    public StackLimitConfig(PluginAddonCore plugin) {
        this.plugin = plugin;
        load();
    }

    public void load() {
        plugin.saveDefaultConfig();
        plugin.reloadConfig();

        FileConfiguration cfg = plugin.getConfig();

        this.enabled = cfg.getBoolean("spawner-stack-limit.enabled", true);
        this.defaultLimit = Math.max(1, cfg.getInt("spawner-stack-limit.default-limit", 20));
        this.cooldownMs = Math.max(0L, cfg.getLong("spawner-stack-limit.cooldown-ms", 500L));

        List<String> rawPrefixes = cfg.getStringList("spawner-stack-limit.permission-prefixes");
        if (rawPrefixes.isEmpty()) {
            rawPrefixes = List.of("pluginaddoncore.spawner.stacklimit.", "stacklimit.");
        }
        this.permissionPrefixes = rawPrefixes.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> {
                    String trimmed = s.trim().toLowerCase(Locale.ROOT);
                    return trimmed.endsWith(".") ? trimmed : trimmed + ".";
                })
                .distinct()
                .toList();

        List<String> rawBypasses = cfg.getStringList("spawner-stack-limit.bypass-permissions");
        if (rawBypasses.isEmpty()) {
            rawBypasses = List.of("pluginaddoncore.spawner.stacklimit.bypass", "stacklimit.bypass");
        }
        this.bypassPermissions = rawBypasses.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toLowerCase(Locale.ROOT))
                .distinct()
                .toList();

        this.limitReachedRaw = cfg.getString(
                "spawner-stack-limit.messages.limit-reached",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <gray>Du hast dein maximales Spawner-Stapellimit von <#55C4FF><limit></#55C4FF> erreicht."
        );
        this.partialBlockedRaw = cfg.getString(
                "spawner-stack-limit.messages.partial-blocked",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <gray>Du kannst maximal <#55C4FF><limit></#55C4FF> Spawner stapeln (noch <#55C4FF><remaining></#55C4FF> frei)."
        );
        this.reloadSuccessRaw = cfg.getString(
                "spawner-stack-limit.messages.reload-success",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <green>Die Konfiguration wurde erfolgreich neu geladen."
        );
        this.noPermissionRaw = cfg.getString(
                "spawner-stack-limit.messages.no-permission",
                "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» <red>Dazu hast du keine Berechtigung."
        );
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getDefaultLimit() {
        return defaultLimit;
    }

    public long getCooldownMs() {
        return cooldownMs;
    }

    public List<String> getPermissionPrefixes() {
        return permissionPrefixes;
    }

    public List<String> getBypassPermissions() {
        return bypassPermissions;
    }

    public Component formatLimitReached(int limit) {
        return MINI_MESSAGE.deserialize(
                limitReachedRaw,
                Placeholder.unparsed("limit", String.valueOf(limit))
        );
    }

    public Component formatPartialBlocked(int limit, int remaining) {
        return MINI_MESSAGE.deserialize(
                partialBlockedRaw,
                Placeholder.unparsed("limit", String.valueOf(limit)),
                Placeholder.unparsed("remaining", String.valueOf(remaining))
        );
    }

    public Component formatReloadSuccess() {
        return MINI_MESSAGE.deserialize(reloadSuccessRaw);
    }

    public Component formatNoPermission() {
        return MINI_MESSAGE.deserialize(noPermissionRaw);
    }
}
