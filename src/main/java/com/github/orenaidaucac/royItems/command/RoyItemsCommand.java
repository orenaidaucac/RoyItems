package com.github.orenaidaucac.royItems.command;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.core.platform.PlatformScheduler;
import com.github.orenaidaucac.royItems.core.text.TextUtility;
import com.github.orenaidaucac.royItems.gui.EditorGUIManager;
import com.github.orenaidaucac.royItems.item.*;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Command handler and full context-aware tab completer for /royitems and /ri.
 */
public class RoyItemsCommand implements CommandExecutor, TabCompleter {

    private final RoyItems plugin;
    private final ItemRegistry registry;
    private final ItemBuilder itemBuilder;
    private final ItemPDCManager pdcManager;
    private final EditorGUIManager guiManager;
    private final PlatformScheduler scheduler;

    public RoyItemsCommand(RoyItems plugin) {
        this.plugin = plugin;
        this.registry = plugin.getItemRegistry();
        this.itemBuilder = plugin.getItemBuilder();
        this.pdcManager = plugin.getItemPDCManager();
        this.guiManager = plugin.getEditorGUIManager();
        this.scheduler = plugin.getPlatformScheduler();
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (command.getName().equalsIgnoreCase("skilleffects")) {
            return handleSkillEffectsCommand(sender, args, 0);
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sendHelp(sender);
            return true;
        }

        String sub = args[0].toLowerCase();

        switch (sub) {
            case "reload" -> {
                if (!sender.hasPermission("royitems.command.reload")) {
                    plugin.getMessageManager().send(sender, "no-permission", "&cYou do not have permission to execute this command.", null);
                    return true;
                }
                plugin.reloadAll(sender);
                return true;
            }

            case "editor" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage(TextUtility.formatMessage("&cThis command can only be executed by a player in-game."));
                    return true;
                }
                if (!player.hasPermission("royitems.command.editor")) {
                    player.sendMessage(TextUtility.formatMessage("&cYou do not have permission to access the GUI editor."));
                    return true;
                }
                guiManager.openMainDashboard(player);
                return true;
            }

            case "checkupdate" -> {
                if (!sender.hasPermission("royitems.command.checkupdate") && !sender.hasPermission("royitems.admin") && !sender.isOp()) {
                    plugin.getMessageManager().send(sender, "no-permission", "&cYou do not have permission to execute this command.", null);
                    return true;
                }
                plugin.getMessageManager().send(sender, "checkupdate-checking",
                        "<gradient:#FFD166:#06D6A0>RoyItems</gradient> <dark_gray>»</dark_gray> <gray>Checking for available updates on Modrinth...</gray>", null);

                plugin.getUpdateChecker().checkForUpdates(result -> {
                    plugin.getMessageManager().sendCheckUpdateResult(sender, result);
                });
                return true;
            }

            case "give" -> {
                // /ri give <player|all> <type> <id> <amount>
                if (!sender.hasPermission("royitems.command.give")) {
                    sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to give items."));
                    return true;
                }
                if (args.length < 4) {
                    sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri give <player|all> <type> <id> [amount]"));
                    return true;
                }

                String target = args[1];
                ItemType type = ItemType.fromString(args[2]);
                if (type == null) {
                    sender.sendMessage(TextUtility.formatMessage("&cInvalid Item Type: &f" + args[2]));
                    return true;
                }

                String id = args[3].toLowerCase();
                ItemDefinition def = registry.get(type, id);
                if (def == null) {
                    sender.sendMessage(TextUtility.formatMessage("&cCustom item not found: &f" + type.name() + ":" + id));
                    return true;
                }

                int amount = args.length >= 5 ? parseAmount(args[4]) : 1;
                if (amount <= 0) amount = 1;

                if (target.equalsIgnoreCase("all")) {
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        giveItemToPlayer(online, def, amount);
                    }
                    sender.sendMessage(TextUtility.formatMessage("&aGave &f" + amount + "x " + id + " &ato all online players!"));
                } else {
                    Player p = Bukkit.getPlayer(target);
                    if (p == null || !p.isOnline()) {
                        sender.sendMessage(TextUtility.formatMessage("&cPlayer not found or offline: &f" + target));
                        return true;
                    }
                    giveItemToPlayer(p, def, amount);
                    sender.sendMessage(TextUtility.formatMessage("&aGave &f" + amount + "x " + id + " &ato &f" + p.getName() + "&a!"));
                }
                return true;
            }

            case "take" -> {
                // /ri take <player|all> <type> <id> <amount>
                if (!sender.hasPermission("royitems.command.take")) {
                    sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to take items."));
                    return true;
                }
                if (args.length < 4) {
                    sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri take <player|all> <type> <id> [amount]"));
                    return true;
                }

                String target = args[1];
                ItemType type = ItemType.fromString(args[2]);
                if (type == null) {
                    sender.sendMessage(TextUtility.formatMessage("&cInvalid Item Type: &f" + args[2]));
                    return true;
                }

                String id = args[3].toLowerCase();
                int amount = args.length >= 5 ? parseAmount(args[4]) : 1;
                if (amount <= 0) amount = 1;

                if (target.equalsIgnoreCase("all")) {
                    for (Player online : Bukkit.getOnlinePlayers()) {
                        takeItemFromPlayer(online, type, id, amount);
                    }
                    sender.sendMessage(TextUtility.formatMessage("&aTook up to &f" + amount + "x " + id + " &afrom all players!"));
                } else {
                    Player p = Bukkit.getPlayer(target);
                    if (p == null || !p.isOnline()) {
                        sender.sendMessage(TextUtility.formatMessage("&cPlayer not found: &f" + target));
                        return true;
                    }
                    int removed = takeItemFromPlayer(p, type, id, amount);
                    sender.sendMessage(TextUtility.formatMessage("&aRemoved &f" + removed + "x " + id + " &afrom &f" + p.getName() + "&a!"));
                }
                return true;
            }

            case "drop" -> {
                // /ri drop <player|all> <type> <id> <amount>
                // /ri drop <world> <x> <y> <z> <type> <id> <amount>
                if (!sender.hasPermission("royitems.command.drop")) {
                    sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to drop items."));
                    return true;
                }

                if (args.length >= 7) {
                    // Location drop
                    World world = Bukkit.getWorld(args[1]);
                    if (world == null) {
                        sender.sendMessage(TextUtility.formatMessage("&cWorld not found: &f" + args[1]));
                        return true;
                    }
                    try {
                        double x = Double.parseDouble(args[2]);
                        double y = Double.parseDouble(args[3]);
                        double z = Double.parseDouble(args[4]);
                        ItemType type = ItemType.fromString(args[5]);
                        String id = args[6].toLowerCase();
                        ItemDefinition def = registry.get(type, id);
                        if (def == null) {
                            sender.sendMessage(TextUtility.formatMessage("&cItem not found: &f" + id));
                            return true;
                        }
                        int amount = args.length >= 8 ? parseAmount(args[7]) : 1;

                        Location loc = new Location(world, x, y, z);
                        scheduler.runLocation(loc, () -> {
                            ItemStack dropStack = itemBuilder.build(def, amount);
                            world.dropItemNaturally(loc, dropStack);
                        });
                        sender.sendMessage(TextUtility.formatMessage("&aDropped &f" + amount + "x " + id + " &aat specified location!"));
                    } catch (NumberFormatException e) {
                        sender.sendMessage(TextUtility.formatMessage("&cInvalid coordinates format."));
                    }
                    return true;
                } else if (args.length >= 4) {
                    // Player drop
                    String target = args[1];
                    ItemType type = ItemType.fromString(args[2]);
                    String id = args[3].toLowerCase();
                    ItemDefinition def = registry.get(type, id);
                    if (def == null) {
                        sender.sendMessage(TextUtility.formatMessage("&cItem not found: &f" + id));
                        return true;
                    }
                    int amount = args.length >= 5 ? parseAmount(args[4]) : 1;

                    if (target.equalsIgnoreCase("all")) {
                        for (Player p : Bukkit.getOnlinePlayers()) {
                            scheduler.runEntity(p, () -> {
                                ItemStack dropStack = itemBuilder.build(def, amount);
                                p.getWorld().dropItemNaturally(p.getLocation(), dropStack);
                            });
                        }
                        sender.sendMessage(TextUtility.formatMessage("&aDropped &f" + amount + "x " + id + " &aat all players' locations!"));
                    } else {
                        Player p = Bukkit.getPlayer(target);
                        if (p == null || !p.isOnline()) {
                            sender.sendMessage(TextUtility.formatMessage("&cPlayer not found: &f" + target));
                            return true;
                        }
                        scheduler.runEntity(p, () -> {
                            ItemStack dropStack = itemBuilder.build(def, amount);
                            p.getWorld().dropItemNaturally(p.getLocation(), dropStack);
                        });
                        sender.sendMessage(TextUtility.formatMessage("&aDropped &f" + amount + "x " + id + " &aat &f" + p.getName() + "&a's location!"));
                    }
                    return true;
                }
            }

            case "station" -> {
                // /ri station open <id> [player]
                // /ri station list
                // /ri station create <id>
                // /ri station delete <id>
                if (args.length < 2) {
                    sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri station <open|list|create|delete> ..."));
                    return true;
                }

                String action = args[1].toLowerCase();
                var sm = plugin.getCraftingStationManager();
                if (sm == null) {
                    sender.sendMessage(TextUtility.formatMessage("&cCrafting Station manager is not initialized!"));
                    return true;
                }

                switch (action) {
                    case "open" -> {
                        if (!sender.hasPermission("royitems.command.station.open") && !sender.hasPermission("royitems.admin")) {
                            sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to execute this command."));
                            return true;
                        }
                        if (args.length < 3) {
                            sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri station open <id> [player]"));
                            return true;
                        }
                        String stationId = args[2].toLowerCase();
                        Player target;
                        if (args.length >= 4) {
                            target = Bukkit.getPlayer(args[3]);
                            if (target == null || !target.isOnline()) {
                                sender.sendMessage(TextUtility.formatMessage("&cPlayer not found: &f" + args[3]));
                                return true;
                            }
                        } else if (sender instanceof Player p) {
                            target = p;
                        } else {
                            sender.sendMessage(TextUtility.formatMessage("&cPlease specify a player: /ri station open <id> <player>"));
                            return true;
                        }
                        sm.openStation(target, stationId, 1);
                        if (!target.equals(sender)) {
                            plugin.getMessageManager().send(sender, "station-opened", Map.of(
                                    "#station#", stationId,
                                    "#player#", target.getName()
                            ));
                        }
                        return true;
                    }
                    case "list" -> {
                        if (!sender.hasPermission("royitems.command.station.list") && !sender.hasPermission("royitems.admin")) {
                            sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to execute this command."));
                            return true;
                        }
                        if (sender instanceof Player p) {
                            new com.github.orenaidaucac.royItems.station.CraftingStationListGui(sm, p).open();
                        } else {
                            plugin.getMessageManager().send(sender, "station-list-header", Map.of("#count#", String.valueOf(sm.getStations().size())));
                            for (var st : sm.getStations()) {
                                plugin.getMessageManager().send(sender, "station-list-item", Map.of(
                                        "#id#", st.getId(),
                                        "#title#", st.getTitle(),
                                        "#recipes#", String.valueOf(st.getRecipes().size())
                                ));
                            }
                        }
                        return true;
                    }
                    case "create" -> {
                        if (!sender.hasPermission("royitems.command.station.create") && !sender.hasPermission("royitems.admin")) {
                            sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to execute this command."));
                            return true;
                        }
                        if (args.length < 3) {
                            sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri station create <id>"));
                            return true;
                        }
                        String newId = args[2].toLowerCase();
                        boolean created = sm.createStation(newId);
                        if (created) {
                            plugin.getMessageManager().send(sender, "station-created", Map.of("#station#", newId));
                        } else {
                            plugin.getMessageManager().send(sender, "station-create-failed", Map.of("#station#", newId));
                        }
                        return true;
                    }
                    case "delete" -> {
                        if (!sender.hasPermission("royitems.command.station.delete") && !sender.hasPermission("royitems.admin")) {
                            sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to execute this command."));
                            return true;
                        }
                        if (args.length < 3) {
                            sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri station delete <id>"));
                            return true;
                        }
                        String delId = args[2].toLowerCase();
                        boolean deleted = sm.deleteStation(delId);
                        if (deleted) {
                            plugin.getMessageManager().send(sender, "station-deleted", Map.of("#station#", delId));
                        } else {
                            plugin.getMessageManager().send(sender, "station-delete-failed", Map.of("#station#", delId));
                        }
                        return true;
                    }
                    default -> {
                        sender.sendMessage(TextUtility.formatMessage("&cUnknown action. Use: /ri station <open|list|create|delete>"));
                        return true;
                    }
                }
            }

            case "dummy" -> {
                // /ri dummy spawn <dummy_id> [mob_type]
                // /ri dummy despawn <dummy_id|all>
                if (!sender.hasPermission("royitems.command.dummy") && !sender.hasPermission("royitems.admin") && !sender.isOp()) {
                    sender.sendMessage(TextUtility.formatMessage("&cYou do not have permission to execute this command."));
                    return true;
                }
                if (args.length < 2) {
                    sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri dummy <spawn|despawn> ..."));
                    return true;
                }
                String action = args[1].toLowerCase();
                var dm = plugin.getDummyManager();
                if (dm == null) {
                    sender.sendMessage(TextUtility.formatMessage("&cDummy manager is not initialized!"));
                    return true;
                }
                switch (action) {
                    case "spawn" -> {
                        if (!(sender instanceof Player player)) {
                            sender.sendMessage(TextUtility.formatMessage("&cThis command can only be executed by a player in-game."));
                            return true;
                        }
                        if (args.length < 3) {
                            player.sendMessage(TextUtility.formatMessage("&cUsage: /ri dummy spawn <dummy_id> [mob_type]"));
                            return true;
                        }
                        String dummyId = args[2].toLowerCase();
                        String mobType = args.length >= 4 ? args[3] : "ZOMBIE";

                        // Get block target that player is looking at (up to 7 blocks away)
                        Block targetBlock = player.getTargetBlockExact(7);
                        Location spawnLoc;
                        if (targetBlock != null) {
                            if (targetBlock.isPassable()) {
                                spawnLoc = targetBlock.getLocation().clone().add(0.5, 0.0, 0.5);
                            } else {
                                spawnLoc = targetBlock.getLocation().clone().add(0.5, 1.0, 0.5);
                            }
                        } else {
                            spawnLoc = player.getLocation().getBlock().getLocation().clone().add(0.5, 0.0, 0.5);
                        }

                        // Face towards the player
                        spawnLoc.setYaw(player.getLocation().getYaw() + 180f);
                        spawnLoc.setPitch(0f);

                        var dummy = dm.spawnDummy(dummyId, spawnLoc, mobType, player);
                        if (dummy != null) {
                            player.sendMessage(TextUtility.formatMessage("&aSuccessfully spawned packet training dummy &e" + dummyId
                                    + " &a(&f" + dummy.getMobTypeName() + "&a) centered at target location!"));
                        } else {
                            player.sendMessage(TextUtility.formatMessage("&cFailed to spawn dummy &e" + dummyId + "&c."));
                        }
                        return true;
                    }
                    case "despawn" -> {
                        if (args.length < 3) {
                            sender.sendMessage(TextUtility.formatMessage("&cUsage: /ri dummy despawn <dummy_id|all>"));
                            return true;
                        }
                        String target = args[2].toLowerCase();
                        if (target.equalsIgnoreCase("all")) {
                            int count = dm.despawnAll();
                            sender.sendMessage(TextUtility.formatMessage("&aSuccessfully despawned all &e" + count + " &atraining dummies!"));
                        } else {
                            boolean despawned = dm.despawnDummy(target);
                            if (despawned) {
                                sender.sendMessage(TextUtility.formatMessage("&aSuccessfully despawned training dummy &e" + target + "&a!"));
                            } else {
                                sender.sendMessage(TextUtility.formatMessage("&cTraining dummy not found: &e" + target));
                            }
                        }
                        return true;
                    }
                    default -> {
                        sender.sendMessage(TextUtility.formatMessage("&cUnknown action. Usage: /ri dummy <spawn|despawn>"));
                        return true;
                    }
                }
            }

            case "stats-inventories", "statsinv" -> {
                var sim = plugin.getStatsInventoryManager();
                if (sim == null) {
                    plugin.getMessageManager().send(sender, "statsinv-disabled");
                    return true;
                }
                if (args.length < 2) {
                    plugin.getMessageManager().send(sender, "statsinv-command-usage");
                    return true;
                }
                String action = args[1].toLowerCase(java.util.Locale.ROOT);
                switch (action) {
                    case "list" -> {
                        if (!sender.hasPermission("royitems.statsinv.admin") && !sender.hasPermission("royitems.admin")) {
                            plugin.getMessageManager().send(sender, "no-permission");
                            return true;
                        }
                        var defs = sim.getConfigManager().getAllDefinitions();
                        if (defs.isEmpty()) {
                            plugin.getMessageManager().send(sender, "statsinv-list-empty");
                        } else {
                            plugin.getMessageManager().send(sender, "statsinv-list-header", java.util.Map.of("%count%", String.valueOf(defs.size())));
                            for (var def : defs.values()) {
                                sender.sendMessage(TextUtility.formatMessage("&7• &b" + def.getId()
                                        + " &8(&f" + def.getItemSlots().size() + " slots, aliases: "
                                        + String.join(", ", def.getAliases()) + "&8)"));
                            }
                        }
                        return true;
                    }
                    case "migrate" -> {
                        if (!sender.hasPermission("royitems.statsinv.admin") && !sender.hasPermission("royitems.admin")) {
                            plugin.getMessageManager().send(sender, "no-permission");
                            return true;
                        }
                        if (args.length < 4) {
                            plugin.getMessageManager().send(sender, "statsinv-migrate-usage");
                            return true;
                        }
                        sim.migrateStorage(sender, args[2], args[3]);
                        return true;
                    }
                    case "open" -> {
                        if (args.length < 3) {
                            plugin.getMessageManager().send(sender, "statsinv-open-usage");
                            return true;
                        }
                        String targetName = args[2];
                        String invId = args.length >= 4 ? args[3].toLowerCase(java.util.Locale.ROOT)
                                : sim.getConfigManager().getAllDefinitions().keySet().stream().findFirst().orElse("accessories");

                        if (!(sender instanceof Player viewer)) {
                            Player targetOnline = Bukkit.getPlayerExact(targetName);
                            if (targetOnline == null || !targetOnline.isOnline()) {
                                plugin.getMessageManager().send(sender, "player-not-found", java.util.Map.of("%player%", targetName));
                                return true;
                            }
                            sim.openInventory(targetOnline, targetOnline.getUniqueId(), targetOnline.getName(), invId);
                            plugin.getMessageManager().send(sender, "statsinv-opened-for-player",
                                    java.util.Map.of("%player%", targetOnline.getName(), "%id%", invId));
                            return true;
                        }

                        Player targetOnline = Bukkit.getPlayerExact(targetName);
                        if (targetOnline != null) {
                            sim.openInventory(viewer, targetOnline.getUniqueId(), targetOnline.getName(), invId);
                            return true;
                        }

                        if (!viewer.hasPermission("royitems.statsinv.open.others") && !viewer.hasPermission("royitems.statsinv.admin")) {
                            plugin.getMessageManager().send(viewer, "no-permission");
                            return true;
                        }

                        // Resolve offline player UUID via storage first, fallback to Bukkit OfflinePlayer cache
                        plugin.getPlatformScheduler().runAsync(() -> {
                            java.util.UUID offlineId = sim.getStorage() != null ? sim.getStorage().findUuidByName(targetName) : null;
                            if (offlineId == null) {
                                org.bukkit.OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(targetName);
                                if (cached != null) offlineId = cached.getUniqueId();
                            }
                            final java.util.UUID finalId = offlineId;
                            plugin.getPlatformScheduler().runEntity(viewer, () -> {
                                if (!viewer.isOnline()) return;
                                if (finalId == null) {
                                    plugin.getMessageManager().send(viewer, "player-not-found", java.util.Map.of("%player%", targetName));
                                    return;
                                }
                                sim.openInventory(viewer, finalId, targetName, invId);
                            });
                        });
                        return true;
                    }
                    default -> {
                        plugin.getMessageManager().send(sender, "statsinv-command-usage");
                        return true;
                    }
                }
            }

            case "pet", "pets" -> {
                if (!(sender instanceof Player player)) {
                    plugin.getMessageManager().send(sender, "player-only");
                    return true;
                }
                var petMgr = plugin.getCosmeticPetManager();
                if (petMgr == null) {
                    plugin.getMessageManager().send(sender, "pet-disabled");
                    return true;
                }
                String[] petArgs = new String[Math.max(0, args.length - 1)];
                if (args.length > 1) {
                    System.arraycopy(args, 1, petArgs, 0, args.length - 1);
                }
                petMgr.handlePetCommand(player, petArgs);
                return true;
            }

            case "skilleffects" -> {
                return handleSkillEffectsCommand(sender, args, 1);
            }

            case "skills" -> {
                if (!sender.hasPermission("royitems.admin")) {
                    plugin.getMessageManager().send(sender, "no-permission");
                    return true;
                }
                if (args.length >= 2 && args[1].equalsIgnoreCase("reset")) {
                    if (plugin.getSkillManager() != null) {
                        plugin.getSkillManager().getExecutor().getMetrics().reset();
                    }
                    plugin.getMessageManager().send(sender, "skills-stats-reset");
                    return true;
                }
                return handleSkillsStatsCommand(sender);
            }
        }

        sendHelp(sender);
        return true;
    }

    private void giveItemToPlayer(Player player, ItemDefinition def, int amount) {
        scheduler.runEntity(player, () -> {
            ItemStack item = itemBuilder.build(def, amount);
            HashMap<Integer, ItemStack> overflow = player.getInventory().addItem(item);
            if (!overflow.isEmpty()) {
                for (ItemStack dropItem : overflow.values()) {
                    player.getWorld().dropItemNaturally(player.getLocation(), dropItem);
                }
            }
        });
    }

    private int takeItemFromPlayer(Player player, ItemType type, String id, int amountToTake) {
        ItemStack[] contents = player.getInventory().getContents();
        int remaining = amountToTake;

        for (int i = 0; i < contents.length && remaining > 0; i++) {
            ItemStack item = contents[i];
            if (item != null && pdcManager.isRoyItem(item)) {
                if (pdcManager.getType(item) == type && pdcManager.getId(item).equalsIgnoreCase(id)) {
                    if (item.getAmount() <= remaining) {
                        remaining -= item.getAmount();
                        contents[i] = null;
                    } else {
                        item.setAmount(item.getAmount() - remaining);
                        remaining = 0;
                    }
                }
            }
        }
        player.getInventory().setContents(contents);
        return amountToTake - remaining;
    }

    public static int parseAmount(String input) {
        if (input == null || input.isEmpty()) return 1;
        input = input.trim();
        if (input.contains("-")) {
            String[] parts = input.split("-");
            try {
                int min = Integer.parseInt(parts[0].trim());
                int max = Integer.parseInt(parts[1].trim());
                if (max < min) {
                    int temp = min; min = max; max = temp;
                }
                return ThreadLocalRandom.current().nextInt(min, max + 1);
            } catch (Exception ignored) {}
        }
        try {
            return Integer.parseInt(input);
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private void sendHelp(CommandSender sender) {
        sender.sendMessage(TextUtility.formatMessage("&6&lRoyItems &7— &eAdvanced MMORPG Items Engine v" + plugin.getPluginMeta().getVersion()));
        sender.sendMessage(TextUtility.formatMessage("&e/ri help &7- Display help message"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri reload &7- Reload all configs, items, and lore formats"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri editor &7- Open Ingame GUI Editor"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri checkupdate &7- Check for plugin updates and new releases"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri give <player|all> <type> <id> [amount] &7- Give custom item"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri take <player|all> <type> <id> [amount] &7- Remove custom item"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri drop <player|all> <type> <id> [amount] &7- Drop item at player"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri drop <world> <x> <y> <z> <type> <id> [amount] &7- Drop at location"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri skills stats &7- View Custom Skills runtime performance stats"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri skilleffects [full|reduced|off] &7- Toggle personal skill visuals"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri station open <id> [player] &7- Open a crafting station GUI"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri station list &7- Open interactive Crafting Station list GUI"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri station create <id> &7- Create a new sample crafting station"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri station delete <id> &7- Permanently delete a crafting station"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri dummy spawn <id> [mob_type] &7- Spawn packet-based DPS training dummy"));
        sender.sendMessage(TextUtility.formatMessage("&e/ri dummy despawn <id|all> &7- Despawn training dummy and cleanup hologram"));
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (command.getName().equalsIgnoreCase("skilleffects")) {
            if (args.length == 1) {
                return filterPrefix(List.of("full", "reduced", "off"), args[0]);
            }
            return List.of();
        }
        List<String> completions = new ArrayList<>();

        if (args.length == 1) {
            List<String> subs = List.of("help", "reload", "editor", "checkupdate", "give", "take", "drop", "station", "dummy", "stats-inventories", "statsinv", "pet", "skills", "skilleffects");
            for (String s : subs) {
                if (s.startsWith(args[0].toLowerCase())) completions.add(s);
            }
            return completions;
        }

        String sub = args[0].toLowerCase();

        if (sub.equals("dummy")) {
            if (args.length == 2) {
                List<String> actions = List.of("spawn", "despawn");
                for (String a : actions) {
                    if (a.startsWith(args[1].toLowerCase())) completions.add(a);
                }
                return completions;
            }
            if (args.length == 3) {
                String act = args[1].toLowerCase();
                if (act.equals("despawn")) {
                    completions.add("all");
                    var dm = plugin.getDummyManager();
                    if (dm != null) {
                        for (var d : dm.getDummies()) {
                            if (d.getId().toLowerCase().startsWith(args[2].toLowerCase())) {
                                completions.add(d.getId());
                            }
                        }
                    }
                } else if (act.equals("spawn")) {
                    completions.add("dummy_1");
                    completions.add("target_dummy");
                }
                return completions;
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("spawn")) {
                List<String> mobTypes = List.of(
                        "ZOMBIE", "SKELETON", "IRON_GOLEM", "VILLAGER", "CREEPER",
                        "ENDERMAN", "PIGLIN", "WITHER_SKELETON", "BLAZE", "WARDEN",
                        "BREEZE", "ARMOR_STAND", "COW", "SHEEP", "WOLF"
                );
                for (String m : mobTypes) {
                    if (m.toLowerCase().startsWith(args[3].toLowerCase())) completions.add(m);
                }
                return completions;
            }
        }

        if (sub.equals("pet") || sub.equals("pets")) {
            if (args.length == 2) {
                for (String a : List.of("gui", "scale", "animation", "toggle", "others", "names", "side", "showcase")) {
                    if (a.startsWith(args[1].toLowerCase())) completions.add(a);
                }
                return completions;
            }
            if (args.length == 3 && (args[1].equalsIgnoreCase("animation") || args[1].equalsIgnoreCase("anim"))
                    && plugin.getCosmeticPetManager() != null) {
                for (String animId : plugin.getCosmeticPetManager().getConfig().getAnimations().keySet()) {
                    if (animId.toLowerCase().startsWith(args[2].toLowerCase())) completions.add(animId);
                }
                return completions;
            }
        }

        if (sub.equals("stats-inventories") || sub.equals("statsinv")) {
            if (args.length == 2) {
                for (String a : List.of("open", "list", "migrate")) {
                    if (a.startsWith(args[1].toLowerCase())) completions.add(a);
                }
                return completions;
            }
            String act = args[1].toLowerCase();
            if (act.equals("open")) {
                if (args.length == 3) {
                    for (Player p : Bukkit.getOnlinePlayers()) {
                        if (p.getName().toLowerCase().startsWith(args[2].toLowerCase())) completions.add(p.getName());
                    }
                    return completions;
                }
                if (args.length == 4 && plugin.getStatsInventoryManager() != null) {
                    for (String id : plugin.getStatsInventoryManager().getConfigManager().getAllDefinitions().keySet()) {
                        if (id.startsWith(args[3].toLowerCase())) completions.add(id);
                    }
                    return completions;
                }
            } else if (act.equals("migrate") && (args.length == 3 || args.length == 4)) {
                for (String st : List.of("YAML", "SQLITE", "MYSQL")) {
                    if (st.toLowerCase().startsWith(args[args.length - 1].toLowerCase())) completions.add(st);
                }
                return completions;
            }
        }

        if (sub.equals("station")) {
            if (args.length == 2) {
                List<String> actions = List.of("open", "list", "create", "delete");
                for (String a : actions) {
                    if (a.startsWith(args[1].toLowerCase())) completions.add(a);
                }
                return completions;
            }
            if (args.length == 3) {
                String act = args[1].toLowerCase();
                if (act.equals("open") || act.equals("delete")) {
                    var sm = plugin.getCraftingStationManager();
                    if (sm != null) {
                        for (var st : sm.getStations()) {
                            if (st.getId().toLowerCase().startsWith(args[2].toLowerCase())) completions.add(st.getId());
                        }
                    }
                }
                return completions;
            }
            if (args.length == 4 && args[1].equalsIgnoreCase("open")) {
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase().startsWith(args[3].toLowerCase())) completions.add(p.getName());
                }
                return completions;
            }
        }

        if (sub.equals("give") || sub.equals("take")) {
            if (args.length == 2) {
                completions.add("all");
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (p.getName().toLowerCase().startsWith(args[1].toLowerCase())) completions.add(p.getName());
                }
                return completions;
            }
            if (args.length == 3) {
                for (ItemType type : ItemType.values()) {
                    if (type.name().toLowerCase().startsWith(args[2].toLowerCase())) completions.add(type.name());
                }
                return completions;
            }
            if (args.length == 4) {
                ItemType type = ItemType.fromString(args[2]);
                if (type != null) {
                    for (ItemDefinition def : registry.getByType(type)) {
                        if (def.getId().toLowerCase().startsWith(args[3].toLowerCase())) completions.add(def.getId());
                    }
                }
                return completions;
            }
            if (args.length == 5) {
                return List.of("1", "1-3", "5", "10", "1-64");
            }
        }

        if (sub.equals("drop")) {
            if (args.length == 2) {
                completions.add("all");
                for (World w : Bukkit.getWorlds()) completions.add(w.getName());
                for (Player p : Bukkit.getOnlinePlayers()) completions.add(p.getName());
                return completions;
            }
            if (args.length == 3) {
                for (ItemType type : ItemType.values()) completions.add(type.name());
                return completions;
            }
            if (args.length == 4) {
                ItemType type = ItemType.fromString(args[2]);
                if (type != null) {
                    for (ItemDefinition def : registry.getByType(type)) {
                        completions.add(def.getId());
                    }
                }
                return completions;
            }
        }

        if (sub.equals("skilleffects") && args.length == 2) {
            return filterPrefix(List.of("full", "reduced", "off"), args[1]);
        }
        if (sub.equals("skills") && args.length == 2) {
            return filterPrefix(List.of("stats", "reset"), args[1]);
        }

        return completions;
    }

    private boolean handleSkillEffectsCommand(CommandSender sender, String[] args, int offset) {
        if (!(sender instanceof Player player)) {
            plugin.getMessageManager().send(sender, "player-only");
            return true;
        }
        if (!sender.hasPermission("royitems.skilleffects")) {
            plugin.getMessageManager().send(sender, "no-permission");
            return true;
        }
        var sm = plugin.getSkillManager();
        if (sm == null) return true;
        var prefs = sm.getExecutor().getVisualPreferences();
        com.github.orenaidaucac.royItems.skill.runtime.SkillPlayerVisualPreferences.VisualLevel next;
        if (args.length <= offset) {
            var cur = prefs.getLevel(player);
            next = switch (cur) {
                case FULL -> com.github.orenaidaucac.royItems.skill.runtime.SkillPlayerVisualPreferences.VisualLevel.REDUCED;
                case REDUCED -> com.github.orenaidaucac.royItems.skill.runtime.SkillPlayerVisualPreferences.VisualLevel.OFF;
                case OFF -> com.github.orenaidaucac.royItems.skill.runtime.SkillPlayerVisualPreferences.VisualLevel.FULL;
            };
        } else {
            next = com.github.orenaidaucac.royItems.skill.runtime.SkillPlayerVisualPreferences.VisualLevel.fromString(args[offset]);
            if (next == null) {
                plugin.getMessageManager().send(sender, "skill-effects-usage");
                return true;
            }
        }
        prefs.setLevel(player, next);
        plugin.getMessageManager().send(sender, "skill-effects-set", Map.of("level", next.name()));
        return true;
    }

    private boolean handleSkillsStatsCommand(CommandSender sender) {
        var sm = plugin.getSkillManager();
        if (sm == null) return true;
        var exec = sm.getExecutor();
        var qc = exec.getQualityController();
        var m = exec.getMetrics();
        var mm = plugin.getMessageManager();

        mm.send(sender, "skills-stats-header");
        mm.send(sender, "skills-stats-summary", Map.of(
                "executions", String.valueOf(m.getSkillExecutions()),
                "eps", String.format(java.util.Locale.US, "%.1f", m.getExecutionsPerSecond()),
                "tier", qc.getCurrentTier().name(),
                "tps", String.format(java.util.Locale.US, "%.2f", qc.getLastMeasuredTps()),
                "mspt", String.format(java.util.Locale.US, "%.1f", qc.getLastMeasuredMspt()),
                "tasks", String.valueOf(exec.getActiveTaskCount())
        ));
        mm.send(sender, "skills-stats-effects", Map.of(
                "particles_sent", String.valueOf(m.getParticlesDispatched()),
                "particles_saved", String.valueOf(m.getParticlesCulledOrBudgeted()),
                "sounds_deduped", String.valueOf(m.getSoundsDeduped()),
                "visuals_throttled", String.valueOf(m.getVisualsThrottled()),
                "cache_hits", String.valueOf(m.getTargetCacheHits()),
                "cache_misses", String.valueOf(m.getTargetCacheMisses())
        ));
        var top = m.getTopSkills(5);
        if (!top.isEmpty()) {
            mm.send(sender, "skills-stats-top-header");
            for (int i = 0; i < top.size(); i++) {
                var entry = top.get(i);
                mm.send(sender, "skills-stats-top-entry", Map.of(
                        "rank", String.valueOf(i + 1),
                        "skill", entry.skillId(),
                        "count", String.valueOf(entry.count())
                ));
            }
        }
        return true;
    }

    private static List<String> filterPrefix(List<String> options, String prefix) {
        String lower = prefix == null ? "" : prefix.toLowerCase(java.util.Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String opt : options) {
            if (opt.startsWith(lower)) out.add(opt);
        }
        return out;
    }
}
