package de.Z7534.pluginAddonCore.command;

import de.Z7534.pluginAddonCore.PluginAddonCore;
import de.Z7534.pluginAddonCore.chestshop.config.ChestShopStorageConfig;
import de.Z7534.pluginAddonCore.chestshop.service.ChestShopPageService;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopRecord;
import de.Z7534.pluginAddonCore.chestshop.storage.ChestShopStorageManager;
import de.Z7534.pluginAddonCore.spawner.config.SellMultiplierConfig;
import de.Z7534.pluginAddonCore.spawner.config.StackLimitConfig;
import de.Z7534.pluginAddonCore.spawner.coreprotect.SpawnerCoreProtectBridge;
import de.Z7534.pluginAddonCore.spawner.coreprotect.SpawnerCoreProtectConfig;
import de.Z7534.pluginAddonCore.spawner.service.GlobalSellBoostManager;
import de.Z7534.pluginAddonCore.spawner.service.SellMultiplierService;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Modularer Verwaltungsbefehl fuer PluginAddonCore ({@code /pluginaddoncore}, Aliase {@code /pac}, {@code /addoncore}):
 * <ul>
 *     <li>Spawner-Modul ({@code pluginaddoncore.spawner.admin}):
 *         {@code /pac spawner reload}, {@code /pac spawner multi [Spieler]}</li>
 *     <li>ChestShop-Modul ({@code pluginaddoncore.chestshop.admin}):
 *         {@code /pac chestshop reload}, {@code /pac chestshop pages [Spieler]}, {@code /pac chestshop info}</li>
 *     <li>Gesamt-Reload ({@code /pac reload}): laedt alle Module neu, fuer die der Ausfuehrende berechtigt ist.</li>
 * </ul>
 */
public final class PluginAddonCoreCommand implements CommandExecutor, TabCompleter {

    public static final String SPAWNER_ADMIN_PERMISSION = "pluginaddoncore.spawner.admin";
    public static final String CHESTSHOP_ADMIN_PERMISSION = "pluginaddoncore.chestshop.admin";

    private static final String SPAWNER_PREFIX = "<#55C4FF><bold>ꜱᴛᴏɴᴇꜱᴘᴀᴡɴᴇʀ</bold> <dark_gray>» ";
    private static final MiniMessage MM = MiniMessage.miniMessage();

    private final PluginAddonCore plugin;
    private final StackLimitConfig stackLimitConfig;
    private final SellMultiplierConfig sellMultiplierConfig;
    private final SellMultiplierService sellMultiplierService;
    private final GlobalSellBoostManager globalSellBoostManager;
    private final SpawnerCoreProtectConfig spawnerCoreProtectConfig;
    private final @Nullable SpawnerCoreProtectBridge spawnerCoreProtectBridge;
    private final ChestShopStorageConfig chestShopConfig;
    private final ChestShopPageService chestShopPageService;
    private final ChestShopStorageManager chestShopStorageManager;

    public PluginAddonCoreCommand(
            PluginAddonCore plugin,
            StackLimitConfig stackLimitConfig,
            SellMultiplierConfig sellMultiplierConfig,
            SellMultiplierService sellMultiplierService,
            GlobalSellBoostManager globalSellBoostManager,
            SpawnerCoreProtectConfig spawnerCoreProtectConfig,
            @Nullable SpawnerCoreProtectBridge spawnerCoreProtectBridge,
            ChestShopStorageConfig chestShopConfig,
            ChestShopPageService chestShopPageService,
            ChestShopStorageManager chestShopStorageManager
    ) {
        this.plugin = plugin;
        this.stackLimitConfig = stackLimitConfig;
        this.sellMultiplierConfig = sellMultiplierConfig;
        this.sellMultiplierService = sellMultiplierService;
        this.globalSellBoostManager = globalSellBoostManager;
        this.spawnerCoreProtectConfig = spawnerCoreProtectConfig;
        this.spawnerCoreProtectBridge = spawnerCoreProtectBridge;
        this.chestShopConfig = chestShopConfig;
        this.chestShopPageService = chestShopPageService;
        this.chestShopStorageManager = chestShopStorageManager;
    }

    @Override
    public boolean onCommand(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String label,
            @NotNull String[] args
    ) {
        boolean hasSpawnerAdmin = sender.hasPermission(SPAWNER_ADMIN_PERMISSION);
        boolean hasChestShopAdmin = sender.hasPermission(CHESTSHOP_ADMIN_PERMISSION);

        if (!hasSpawnerAdmin && !hasChestShopAdmin) {
            sender.sendMessage(stackLimitConfig.formatNoPermission());
            return true;
        }

        if (args.length == 0) {
            sendHelp(sender, label, hasSpawnerAdmin, hasChestShopAdmin);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "reload" -> {
                if (hasSpawnerAdmin && hasChestShopAdmin) {
                    plugin.reloadAllModules();
                    sender.sendMessage(stackLimitConfig.formatReloadSuccess());
                    sender.sendMessage(chestShopConfig.formatReloadSuccess());
                } else if (hasSpawnerAdmin) {
                    plugin.reloadSpawnerModule();
                    sender.sendMessage(stackLimitConfig.formatReloadSuccess());
                } else {
                    plugin.reloadChestShopModule();
                    sender.sendMessage(chestShopConfig.formatReloadSuccess());
                }
            }
            case "spawner" -> handleSpawnerSubcommand(sender, label, args, hasSpawnerAdmin);
            case "chestshop" -> handleChestShopSubcommand(sender, label, args, hasChestShopAdmin);
            default -> sendHelp(sender, label, hasSpawnerAdmin, hasChestShopAdmin);
        }
        return true;
    }

    private void handleSpawnerSubcommand(CommandSender sender, String label, String[] args, boolean hasPermission) {
        if (!hasPermission) {
            sender.sendMessage(stackLimitConfig.formatNoPermission());
            return;
        }
        if (args.length < 2) {
            sendSpawnerHelp(sender, label);
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "reload" -> {
                plugin.reloadSpawnerModule();
                sender.sendMessage(stackLimitConfig.formatReloadSuccess());
            }
            case "multi" -> handleMultiCheck(sender, args);
            case "boost" -> handleSpawnerBoost(sender, args);
            case "coreprotect" -> handleCoreProtectStatus(sender);
            default -> sendSpawnerHelp(sender, label);
        }
    }

    private void handleChestShopSubcommand(CommandSender sender, String label, String[] args, boolean hasPermission) {
        if (!hasPermission) {
            sender.sendMessage(chestShopConfig.formatNoPermission());
            return;
        }
        if (args.length < 2) {
            sendChestShopHelp(sender, label);
            return;
        }
        String action = args[1].toLowerCase(Locale.ROOT);
        switch (action) {
            case "reload" -> {
                plugin.reloadChestShopModule();
                sender.sendMessage(chestShopConfig.formatReloadSuccess());
            }
            case "pages" -> handleChestShopPagesCheck(sender, args);
            case "info" -> handleChestShopInfo(sender);
            default -> sendChestShopHelp(sender, label);
        }
    }

    private @Nullable Player resolveTargetPlayer(CommandSender sender, String[] args, String usageHint, boolean spawnerPrefix) {
        if (args.length > 2) {
            Player target = Bukkit.getPlayerExact(args[2]);
            if (target == null) {
                String msg = "<red>Spieler <white>" + MM.escapeTags(args[2]) + " <red>ist nicht online.";
                if (spawnerPrefix) sendSpawner(sender, msg); else sendChestShop(sender, msg);
            }
            return target;
        }
        if (sender instanceof Player player) {
            return player;
        }
        String msg = "<red>Bitte gib einen Online-Spieler an: <gray>" + usageHint;
        if (spawnerPrefix) sendSpawner(sender, msg); else sendChestShop(sender, msg);
        return null;
    }

    private void handleMultiCheck(CommandSender sender, String[] args) {
        Player target = resolveTargetPlayer(sender, args, "/pac spawner multi <Spieler>", true);
        if (target == null) return;

        double base = sellMultiplierConfig.getBaseMultiplier();
        double perm = sellMultiplierService.resolvePermissionMultiplier(target);
        double globalBoost = sellMultiplierService.getActiveGlobalBoostMultiplier();
        double effective = sellMultiplierService.resolveEffectiveMultiplier(target);

        String status = sellMultiplierConfig.isEnabled() ? "<green>ᴀᴋᴛɪᴠ" : "<red>ᴅᴇᴀᴋᴛɪᴠɪᴇʀᴛ";
        String boostSuffix = globalSellBoostManager != null && globalSellBoostManager.isBoostActive()
                ? ", <green>ʙᴏᴏꜱᴛ: x" + SellMultiplierConfig.formatCleanNumber(globalBoost)
                + " (" + GlobalSellBoostManager.formatDuration(globalSellBoostManager.getRemainingMillis()) + ")"
                : "";
        sendSpawner(sender, "<gray>ꜱᴇʟʟ-ᴍᴜʟᴛɪᴘʟɪᴋᴀᴛᴏʀ ꜰüʀ <#55C4FF>" + MM.escapeTags(target.getName())
                + " <dark_gray>(" + status + "<dark_gray>): <#55C4FF>x"
                + SellMultiplierConfig.formatCleanNumber(effective)
                + " <dark_gray>(<gray>ʙᴀꜱɪꜱ: x" + SellMultiplierConfig.formatCleanNumber(base)
                + ", ᴘᴇʀᴍɪꜱꜱɪᴏɴ: x" + SellMultiplierConfig.formatCleanNumber(perm) + boostSuffix + "<dark_gray>)");
    }

    private void handleSpawnerBoost(CommandSender sender, String[] args) {
        if (globalSellBoostManager == null) {
            sendSpawner(sender, "<red>ᴅᴀꜱ ʙᴏᴏꜱᴛᴇʀ-ꜱʏꜱᴛᴇᴍ ɪꜱᴛ ɴɪᴄʜᴛ ᴠᴇʀꜰüɢʙᴀʀ.");
            return;
        }
        if (!sellMultiplierConfig.isGlobalBoostEnabled()) {
            sendSpawner(sender, "<red>ᴅᴇʀ ɢʟᴏʙᴀʟᴇ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ ɪꜱᴛ ɪɴ ᴅᴇʀ ᴄᴏɴꜰɪɢ ᴅᴇᴀᴋᴛɪᴠɪᴇʀᴛ.");
            return;
        }
        if (args.length < 3 || "status".equalsIgnoreCase(args[2])) {
            if (globalSellBoostManager.isBoostActive()) {
                String multi = SellMultiplierConfig.formatCleanNumber(globalSellBoostManager.getActiveMultiplier());
                String remaining = GlobalSellBoostManager.formatDuration(globalSellBoostManager.getRemainingMillis());
                String starter = globalSellBoostManager.getStartedBy() != null ? globalSellBoostManager.getStartedBy() : "Server";
                sendSpawner(sender, "<green>ᴀᴋᴛɪᴠᴇʀ ɢʟᴏʙᴀʟᴇʀ ʙᴏᴏꜱᴛᴇʀ: <#55C4FF>x" + multi
                        + " <dark_gray>| <gray>ʀᴇꜱᴛᴢᴇɪᴛ: <white>" + remaining
                        + " <dark_gray>| <gray>ɢᴇꜱᴛᴀʀᴛᴇᴛ ᴠᴏɴ: <white>" + MM.escapeTags(starter));
            } else {
                sendSpawner(sender, "<gray>ᴀᴋᴛᴜᴇʟʟ ɪꜱᴛ ᴋᴇɪɴ ɢʟᴏʙᴀʟᴇʀ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ ᴀᴋᴛɪᴠ.");
            }
            return;
        }
        if ("stop".equalsIgnoreCase(args[2]) || "off".equalsIgnoreCase(args[2])) {
            if (globalSellBoostManager.stopBoost(false)) {
                sendSpawner(sender, "<yellow>ɢʟᴏʙᴀʟᴇʀ ꜱᴘᴀᴡɴᴇʀ-ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ ᴡᴜʀᴅᴇ ɢᴇꜱᴛᴏᴘᴘᴛ.");
            } else {
                sendSpawner(sender, "<gray>ᴇꜱ ʟäᴜꜰᴛ ᴀᴋᴛᴜᴇʟʟ ᴋᴇɪɴ ɢʟᴏʙᴀʟᴇʀ ʙᴏᴏꜱᴛᴇʀ.");
            }
            return;
        }
        if (args.length < 4) {
            sendSpawner(sender, "<red>ɴᴜᴛᴢᴜɴɢ: <gray>/pac spawner boost <multi> <dauer> <dark_gray>| <gray>status <dark_gray>| <gray>stop");
            return;
        }

        double multiplier;
        try {
            multiplier = Double.parseDouble(args[2].replace(',', '.'));
        } catch (NumberFormatException e) {
            sendSpawner(sender, "<red>ᴜɴɢüʟᴛɪɢᴇʀ ᴍᴜʟᴛɪᴘʟɪᴋᴀᴛᴏʀ: <white>" + MM.escapeTags(args[2]));
            return;
        }

        double maxMulti = sellMultiplierConfig.getGlobalBoostMaxMultiplier();
        if (!Double.isFinite(multiplier) || multiplier <= 0.0 || multiplier == 1.0 || multiplier > maxMulti) {
            sendSpawner(sender, "<red>ᴍᴜʟᴛɪᴘʟɪᴋᴀᴛᴏʀ ᴍᴜꜱꜱ ᴢᴡɪꜱᴄʜᴇɴ <white>0.1 <red>ᴜɴᴅ <white>"
                    + SellMultiplierConfig.formatCleanNumber(maxMulti) + " <red>ʟɪᴇɢᴇɴ (ɴɪᴄʜᴛ 1.0).");
            return;
        }

        long durationMs = GlobalSellBoostManager.parseDurationMillis(args[3]);
        if (durationMs <= 0L) {
            sendSpawner(sender, "<red>ᴜɴɢüʟᴛɪɢᴇ ᴅᴀᴜᴇʀ: <white>" + MM.escapeTags(args[3]) + " <gray>(ᴢ. ʙ. 30m, 2h, 1h30m, 1d)");
            return;
        }

        globalSellBoostManager.startBoost(multiplier, durationMs, sender.getName());
        if (!sellMultiplierConfig.isGlobalBoostBroadcastStart()) {
            sendSpawner(sender, "<green>ɢʟᴏʙᴀʟᴇʀ ʙᴏᴏꜱᴛᴇʀ <#55C4FF>x" + SellMultiplierConfig.formatCleanNumber(multiplier)
                    + " <green>ꜰüʀ <white>" + GlobalSellBoostManager.formatDuration(durationMs) + " <green>ɢᴇꜱᴛᴀʀᴛᴇᴛ.");
        }
    }

    private void handleCoreProtectStatus(CommandSender sender) {
        boolean hooked = spawnerCoreProtectBridge != null && spawnerCoreProtectBridge.isAvailable();
        boolean enabled = spawnerCoreProtectConfig != null && spawnerCoreProtectConfig.isEnabled();
        String hookStatus = hooked
                ? "<green>ᴠᴇʀʙᴜɴᴅᴇɴ <dark_gray>(<gray>ᴀᴘɪ ᴠ" + spawnerCoreProtectBridge.getApiVersion() + "<dark_gray>)"
                : "<red>ɴɪᴄʜᴛ ᴠᴇʀʙᴜɴᴅᴇɴ";
        String configStatus = enabled ? "<green>ᴀᴋᴛɪᴠ" : "<red>ᴅᴇᴀᴋᴛɪᴠɪᴇʀᴛ";
        sendSpawner(sender, "<gray>ᴄᴏʀᴇᴘʀᴏᴛᴇᴄᴛ-ꜱᴘᴀᴡɴᴇʀ-ʟᴏɢɢɪɴɢ: " + configStatus + " <dark_gray>| <gray>ʜᴏᴏᴋ: " + hookStatus);
        if (spawnerCoreProtectConfig != null) {
            sender.sendMessage(MM.deserialize("<dark_gray> • <gray>ᴘʟᴀᴛᴢɪᴇʀᴇɴ/ꜱᴛᴀᴄᴋᴇɴ: " + fmtFlag(spawnerCoreProtectConfig.isLogPlaceAndStack())
                    + " <dark_gray>| <gray>ᴀʙʙᴀᴜᴇɴ/ᴇɴᴛꜰᴇʀɴᴇɴ: " + fmtFlag(spawnerCoreProtectConfig.isLogBreakAndRemove())
                    + " <dark_gray>| <gray>ᴇxᴘʟᴏꜱɪᴏɴᴇɴ: " + fmtFlag(spawnerCoreProtectConfig.isLogExplosions())));
            sender.sendMessage(MM.deserialize("<dark_gray> • <gray>ʟᴀɢᴇʀ-ᴋʟɪᴄᴋꜱ: " + fmtFlag(spawnerCoreProtectConfig.isLogStorageClicks())
                    + " <dark_gray>| <gray>ᴛᴀᴋᴇ-ᴀʟʟ: " + fmtFlag(spawnerCoreProtectConfig.isLogTakeAll())
                    + " <dark_gray>| <gray>ᴅʀᴏᴘ-ᴀʟʟ: " + fmtFlag(spawnerCoreProtectConfig.isLogDropAll())
                    + " <dark_gray>| <gray>ꜱᴇʟʟ-ᴀʟʟ: " + fmtFlag(spawnerCoreProtectConfig.isLogSellAll())));
            sender.sendMessage(MM.deserialize("<dark_gray> • <gray>/ᴄᴏ ɪ ʀᴇᴄʜᴛꜱᴋʟɪᴄᴋ: " + fmtFlag(spawnerCoreProtectConfig.isEnableInspectorRightClick())
                    + " <dark_gray>| <gray>ɪɴᴛᴇʀᴀᴋᴛɪᴏɴᴇɴ: " + fmtFlag(spawnerCoreProtectConfig.isLogInteractions())));
        }
    }

    private static String fmtFlag(boolean value) {
        return value ? "<green>ᴀɴ" : "<red>ᴀᴜꜱ";
    }

    private void handleChestShopPagesCheck(CommandSender sender, String[] args) {
        Player target = resolveTargetPlayer(sender, args, "/pac chestshop pages <Spieler>", false);
        if (target == null) return;

        int allowed = chestShopPageService.resolveAllowedPages(target);
        boolean bypass = chestShopPageService.hasBypass(target);
        String status = chestShopConfig.isEnabled() ? "<green>Aktiv" : "<red>Deaktiviert";

        sendChestShop(sender, "<gray>ChestShop-Seiten fuer <#B28DFF>" + MM.escapeTags(target.getName())
                + " <dark_gray>(" + status + "<dark_gray>): <#B28DFF>" + allowed
                + " <dark_gray>(<gray>Standard: " + chestShopConfig.getDefaultPages()
                + ", Max: " + chestShopConfig.getMaxPages()
                + (bypass ? ", <green>Bypass" : "") + "<dark_gray>)");
    }

    private void handleChestShopInfo(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            sendChestShop(sender, "<red>Dieser Befehl kann nur im Spiel ausgefuehrt werden.");
            return;
        }

        Block targetBlock = player.getTargetBlockExact(6);
        if (targetBlock == null) {
            sendChestShop(sender, "<red>Bitte schaue direkt auf einen ChestShop-Container oder ein Shop-Schild.");
            return;
        }

        ChestShopRecord record = chestShopStorageManager.findByContainerBlock(targetBlock);
        if (record == null) {
            record = chestShopStorageManager.getBySignLocation(targetBlock.getLocation());
        }
        if (record == null) {
            sendChestShop(sender, "<yellow>An dieser Position ist kein erweiterter PhoenixShop-ChestShop registriert.");
            return;
        }

        Inventory phys = chestShopStorageManager.resolvePhysicalInventory(record);
        int physSize = phys != null ? phys.getSize() : 27;
        int allowedPages = chestShopPageService.resolveAllowedPagesForShop(record);
        int highestOccupied = record.getHighestOccupiedPage(physSize);
        int extraItems = record.getTotalExtraItemCount();

        String ownerDisplay = record.getOwnerName() != null ? record.getOwnerName() : "Unbekannt";
        sendChestShop(sender, "<gray>ChestShop von <#B28DFF>" + MM.escapeTags(ownerDisplay)
                + " <dark_gray>| <gray>Modus: <white>" + MM.escapeTags(record.getMode())
                + " <dark_gray>| <gray>Seiten: <#B28DFF>" + allowedPages
                + " <dark_gray>(<gray>belegt bis Seite " + highestOccupied + "<dark_gray>)"
                + " <dark_gray>| <gray>Extra-Items: <green>" + extraItems);
    }

    private void sendHelp(CommandSender sender, String label, boolean hasSpawnerAdmin, boolean hasChestShopAdmin) {
        String cmd = MM.escapeTags(label);
        if (hasSpawnerAdmin) {
            sendSpawnerHelp(sender, cmd);
        }
        if (hasChestShopAdmin) {
            sendChestShopHelp(sender, cmd);
        }
    }

    private void sendSpawnerHelp(CommandSender sender, String cmd) {
        sendSpawner(sender, "<gray>ꜱᴘᴀᴡɴᴇʀ-ᴍᴏᴅᴜʟ ʙᴇꜰᴇʜʟᴇ:");
        sender.sendMessage(MM.deserialize("<dark_gray> • <#55C4FF>/" + cmd + " spawner reload <dark_gray>- <gray>ʟäᴅᴛ ᴅᴀꜱ ꜱᴘᴀᴡɴᴇʀ-ᴍᴏᴅᴜʟ ɴᴇᴜ"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#55C4FF>/" + cmd + " spawner multi [spieler] <dark_gray>- <gray>ᴢᴇɪɢᴛ ᴅᴇɴ ᴀᴋᴛɪᴠᴇɴ ꜱᴇʟʟ-ᴍᴜʟᴛɪᴘʟɪᴋᴀᴛᴏʀ"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#55C4FF>/" + cmd + " spawner boost <multi> <dauer> <dark_gray>- <gray>ꜱᴛᴀʀᴛᴇᴛ ɢʟᴏʙᴀʟᴇɴ ꜱᴇʟʟ-ʙᴏᴏꜱᴛᴇʀ"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#55C4FF>/" + cmd + " spawner boost <status|stop> <dark_gray>- <gray>ꜱᴛᴀᴛᴜꜱ ᴏᴅᴇʀ ꜱᴛᴏᴘᴘ ᴅᴇꜱ ʙᴏᴏꜱᴛᴇʀꜱ"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#55C4FF>/" + cmd + " spawner coreprotect <dark_gray>- <gray>ᴢᴇɪɢᴛ ᴅᴇɴ ᴄᴏʀᴇᴘʀᴏᴛᴇᴄᴛ-ʟᴏɢɢɪɴɢ-ꜱᴛᴀᴛᴜꜱ"));
    }

    private void sendChestShopHelp(CommandSender sender, String cmd) {
        sendChestShop(sender, "<gray>ChestShop-Modul Befehle:");
        sender.sendMessage(MM.deserialize("<dark_gray> • <#B28DFF>/" + cmd + " chestshop reload <dark_gray>- <gray>Laedt das ChestShop-Modul &amp; Prefix neu"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#B28DFF>/" + cmd + " chestshop pages [Spieler] <dark_gray>- <gray>Zeigt die erlaubten ChestShop-Seiten"));
        sender.sendMessage(MM.deserialize("<dark_gray> • <#B28DFF>/" + cmd + " chestshop info <dark_gray>- <gray>Zeigt Lager-Details des anvisierten ChestShops"));
    }

    private void sendSpawner(CommandSender sender, String message) {
        sender.sendMessage(MM.deserialize(SPAWNER_PREFIX + message));
    }

    private void sendChestShop(CommandSender sender, String message) {
        sender.sendMessage(chestShopConfig.formatPrefixed(message));
    }

    @Override
    public @Nullable List<String> onTabComplete(
            @NotNull CommandSender sender,
            @NotNull Command command,
            @NotNull String alias,
            @NotNull String[] args
    ) {
        boolean hasSpawnerAdmin = sender.hasPermission(SPAWNER_ADMIN_PERMISSION);
        boolean hasChestShopAdmin = sender.hasPermission(CHESTSHOP_ADMIN_PERMISSION);
        if (!hasSpawnerAdmin && !hasChestShopAdmin) {
            return List.of();
        }

        if (args.length == 1) {
            List<String> options = new ArrayList<>();
            options.add("reload");
            if (hasSpawnerAdmin) {
                options.add("spawner");
            }
            if (hasChestShopAdmin) {
                options.add("chestshop");
            }
            return filterPrefix(options, args[0]);
        }

        String first = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            if ("spawner".equals(first) && hasSpawnerAdmin) {
                return filterPrefix(List.of("reload", "multi", "boost", "coreprotect"), args[1]);
            }
            if ("chestshop".equals(first) && hasChestShopAdmin) {
                return filterPrefix(List.of("reload", "pages", "info"), args[1]);
            }
            return List.of();
        }

        if (args.length == 3) {
            String second = args[1].toLowerCase(Locale.ROOT);
            if ("spawner".equals(first) && hasSpawnerAdmin) {
                if ("multi".equals(second)) {
                    return filterOnlinePlayers(args[2]);
                }
                if ("boost".equals(second)) {
                    return filterPrefix(List.of("status", "stop", "1.5", "2.0", "2.5", "3.0"), args[2]);
                }
            }
            if ("chestshop".equals(first) && hasChestShopAdmin && "pages".equals(second)) {
                return filterOnlinePlayers(args[2]);
            }
        }

        if (args.length == 4) {
            String second = args[1].toLowerCase(Locale.ROOT);
            if ("spawner".equals(first) && hasSpawnerAdmin && "boost".equals(second)
                    && !"status".equalsIgnoreCase(args[2]) && !"stop".equalsIgnoreCase(args[2])) {
                return filterPrefix(List.of("15m", "30m", "1h", "2h", "6h", "1d"), args[3]);
            }
        }

        return List.of();
    }

    private static List<String> filterOnlinePlayers(String prefix) {
        List<String> onlineNames = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            onlineNames.add(player.getName());
        }
        return filterPrefix(onlineNames, prefix);
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(Locale.ROOT);
        List<String> result = new ArrayList<>();
        for (String opt : options) {
            if (opt.toLowerCase(Locale.ROOT).startsWith(lower)) {
                result.add(opt);
            }
        }
        return result;
    }
}
