package de.Z7534.pluginAddonCore.util;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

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

    private final JavaPlugin plugin;
    private final String repoOwner;
    private final String repoName;
    private final String adminPermission;
    private volatile String latestVersion;
    private volatile String releaseUrl;

    public GitHubUpdateChecker(JavaPlugin plugin, String repoOwner, String repoName, String adminPermission) {
        this.plugin = plugin;
        this.repoOwner = repoOwner;
        this.repoName = repoName;
        this.adminPermission = adminPermission;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        Bukkit.getScheduler().runTaskAsynchronously(plugin, this::checkNow);
    }

    private void checkNow() {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(5))
                    .build();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.github.com/repos/" + repoOwner + "/" + repoName + "/releases/latest"))
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", repoName + "-UpdateChecker")
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200 || response.body() == null) {
                return;
            }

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

            this.latestVersion = stripLeadingV(remoteTag);
            this.releaseUrl = url;
            plugin.getLogger().info("Neues Update verfuegbar fuer " + repoName + ": v" + latestVersion + " (aktuell: v" + current + ") -> " + url);
        } catch (Throwable ignored) {
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String latest = this.latestVersion;
        String url = this.releaseUrl;
        if (latest == null || url == null) {
            return;
        }
        Player player = event.getPlayer();
        if (!player.hasPermission(adminPermission)) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!player.isOnline()) return;
            String current = plugin.getDescription().getVersion();
            String raw = "<dark_gray>[<gradient:#00C9FF:#92FE9D><bold>" + repoName + "</bold></gradient><dark_gray>] "
                    + "<gray>ɴᴇᴜᴇꜱ ᴜᴘᴅᴀᴛᴇ ᴠᴇʀꜰüɢʙᴀʀ: <green>v" + latest + "</green> <dark_gray>(ᴀᴋᴛᴜᴇʟʟ: v" + current + ")</dark_gray> "
                    + "<yellow>[ᴋʟɪᴄᴋ ꜰüʀ ʀᴇʟᴇᴀꜱᴇ]</yellow>";
            Component msg = MiniMessage.miniMessage().deserialize(raw).clickEvent(ClickEvent.openUrl(url));
            player.sendMessage(msg);
        }, 60L);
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