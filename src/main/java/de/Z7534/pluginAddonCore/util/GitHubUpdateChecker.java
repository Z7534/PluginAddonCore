package de.Z7534.pluginAddonCore.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class GitHubUpdateChecker implements Listener {

    private static final Pattern TAG_PATTERN = Pattern.compile("\"tag_name\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern URL_PATTERN = Pattern.compile("\"html_url\"\\s*:\\s*\"([^\"]+)\"");
    private static final long CHECK_INTERVAL_TICKS = 20L * 60L * 5L; // alle 5 Minuten (mit ETag / 304)

    private final JavaPlugin plugin;
    private final String repoOwner;
    private final String repoName;
    private final String adminPermission;
    private volatile String latestVersion;
    private volatile String releaseUrl;
    private volatile String lastNotifiedVersion;
    private volatile String lastEtag;
    private BukkitTask checkTask;

    public GitHubUpdateChecker(JavaPlugin plugin, String repoOwner, String repoName, String adminPermission) {
        this.plugin = plugin;
        this.repoOwner = repoOwner;
        this.repoName = repoName;
        this.adminPermission = adminPermission;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        stop();
        this.checkTask = Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, this::checkNow, 0L, CHECK_INTERVAL_TICKS);
    }

    public void stop() {
        if (this.checkTask != null) {
            this.checkTask.cancel();
            this.checkTask = null;
        }
    }

    private void checkNow() {
        if (!plugin.isEnabled()) {
            return;
        }
        try (HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build()) {
            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.github.com/repos/" + repoOwner + "/" + repoName + "/releases/latest"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", repoName + "-UpdateChecker")
                    .GET();
            String etag = this.lastEtag;
            if (etag != null && !etag.isEmpty()) {
                reqBuilder.header("If-None-Match", etag);
            }

            HttpResponse<String> response = client.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 304) {
                return;
            }
            if (response.statusCode() != 200 || response.body() == null) {
                return;
            }
            response.headers().firstValue("ETag").ifPresent(v -> this.lastEtag = v);

            Matcher tagMatcher = TAG_PATTERN.matcher(response.body());
            if (!tagMatcher.find()) {
                return;
            }
            String remoteTag = tagMatcher.group(1).trim();
            String current = plugin.getDescription().getVersion().trim();
            if (!isNewerVersion(remoteTag, current)) {
                return;
            }

            Matcher urlMatcher = URL_PATTERN.matcher(response.body());
            String url = urlMatcher.find()
                    ? urlMatcher.group(1).trim()
                    : "https://github.com/" + repoOwner + "/" + repoName + "/releases/latest";

            String cleanLatest = stripLeadingV(remoteTag);
            this.latestVersion = cleanLatest;
            this.releaseUrl = url;

            if (!cleanLatest.equals(this.lastNotifiedVersion)) {
                this.lastNotifiedVersion = cleanLatest;
                plugin.getLogger().info("Neues Update verfuegbar fuer " + repoName + ": v" + cleanLatest + " (aktuell: v" + current + ") -> " + url);
                notifyOnlineAdmins(cleanLatest, url);
            }
        } catch (Throwable ignored) {
        }
    }

    private void notifyOnlineAdmins(String latest, String url) {
        if (!plugin.isEnabled()) {
            return;
        }
        Component msg = buildUpdateMessage(latest, url);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!plugin.isEnabled()) return;
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.isOnline() && hasAdminAccess(player)) {
                    player.sendMessage(msg);
                }
            }
        });
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String latest = this.latestVersion;
        String url = this.releaseUrl;
        if (latest == null || url == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!hasAdminAccess(player)) {
            return;
        }
        Component msg = buildUpdateMessage(latest, url);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            player.sendMessage(msg);
        }, 60L);
    }

    private boolean hasAdminAccess(Player player) {
        return player.isOp() || player.hasPermission(adminPermission);
    }

    private Component buildUpdateMessage(String latest, String url) {
        String current = plugin.getDescription().getVersion();
        String raw = "<gradient:#00C9FF:#92FE9D><bold>" + toSmallCaps(repoName) + "</bold></gradient> <dark_gray>»</dark_gray> "
                + "<gray>ɴᴇᴜᴇꜱ ᴜᴘᴅᴀᴛᴇ ᴠᴇʀꜰüɢʙᴀʀ: <green>v" + latest + "</green> <dark_gray>(ᴀᴋᴛᴜᴇʟʟ: v" + current + ")</dark_gray> "
                + "<yellow>[ᴋʟɪᴄᴋ ꜰüʀ ʀᴇʟᴇᴀꜱᴇ]</yellow>";
        Component hover = MiniMessage.miniMessage().deserialize("<gray>öꜰꜰɴᴇᴛ <yellow>" + url + "</yellow>");
        return MiniMessage.miniMessage().deserialize(raw)
                .clickEvent(ClickEvent.openUrl(url))
                .hoverEvent(HoverEvent.showText(hover));
    }

    private static String toSmallCaps(String input) {
        if (input == null) return "";
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = Character.toLowerCase(input.charAt(i));
            sb.append(switch (c) {
                case 'a' -> 'ᴀ'; case 'b' -> 'ʙ'; case 'c' -> 'ᴄ'; case 'd' -> 'ᴅ'; case 'e' -> 'ᴇ';
                case 'f' -> 'ꜰ'; case 'g' -> 'ɢ'; case 'h' -> 'ʜ'; case 'i' -> 'ɪ'; case 'j' -> 'ᴊ';
                case 'k' -> 'ᴋ'; case 'l' -> 'ʟ'; case 'm' -> 'ᴍ'; case 'n' -> 'ɴ'; case 'o' -> 'ᴏ';
                case 'p' -> 'ᴘ'; case 'q' -> 'ǫ'; case 'r' -> 'ʀ'; case 's' -> 'ꜱ'; case 't' -> 'ᴛ';
                case 'u' -> 'ᴜ'; case 'v' -> 'ᴠ'; case 'w' -> 'ᴡ'; case 'x' -> 'x'; case 'y' -> 'ʏ';
                case 'z' -> 'ᴢ'; default -> input.charAt(i);
            });
        }
        return sb.toString();
    }

    public static boolean isNewerVersion(String remote, String current) {
        int[] r = parseParts(remote);
        int[] c = parseParts(current);
        int len = Math.max(r.length, c.length);
        for (int i = 0; i < len; i++) {
            int rv = i < r.length ? r[i] : 0;
            int cv = i < c.length ? c[i] : 0;
            if (rv != cv) {
                return rv > cv;
            }
        }
        return false;
    }

    private static String stripLeadingV(String s) {
        return (s != null && (s.startsWith("v") || s.startsWith("V"))) ? s.substring(1) : s;
    }

    private static int[] parseParts(String version) {
        String clean = stripLeadingV(version == null ? "" : version.trim());
        int dash = clean.indexOf('-');
        if (dash >= 0) clean = clean.substring(0, dash);
        String[] split = clean.split("\\.");
        int[] parts = new int[split.length];
        for (int i = 0; i < split.length; i++) {
            try {
                parts[i] = Integer.parseInt(split[i].replaceAll("[^0-9]", ""));
            } catch (NumberFormatException ignored) {
                parts[i] = 0;
            }
        }
        return parts;
    }
}
