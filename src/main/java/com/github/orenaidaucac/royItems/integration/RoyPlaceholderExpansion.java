package com.github.orenaidaucac.royItems.integration;

import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.github.orenaidaucac.royItems.stat.PlayerStatCache;
import com.github.orenaidaucac.royItems.stat.StatManager;
import com.github.orenaidaucac.royItems.stat.StatType;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.DecimalFormat;

/**
 * PlaceholderAPI expansion for RoyItems.
 */
public class RoyPlaceholderExpansion extends PlaceholderExpansion {

    private final StatManager statManager;
    private final ItemPDCManager pdcManager;
    private final ItemRegistry registry;
    private final DecimalFormat df = new DecimalFormat("#,##0.##");

    public RoyPlaceholderExpansion(StatManager statManager, ItemPDCManager pdcManager, ItemRegistry registry) {
        this.statManager = statManager;
        this.pdcManager = pdcManager;
        this.registry = registry;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "royitems";
    }

    @Override
    public @NotNull String getAuthor() {
        return "orenaidaucac";
    }

    @Override
    public @NotNull String getVersion() {
        return "2026.1.19";
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public @Nullable String onPlaceholderRequest(Player player, @NotNull String params) {
        if (player == null) return "";

        // %royitems_pet_*%
        if (params.startsWith("pet_") && com.github.orenaidaucac.royItems.RoyItems.getInstance() != null) {
            var petMgr = com.github.orenaidaucac.royItems.RoyItems.getInstance().getCosmeticPetManager();
            if (petMgr != null) {
                var settings = petMgr.getSettings(player.getUniqueId());
                if (params.equalsIgnoreCase("pet_visible_count")) {
                    return String.valueOf(petMgr.getVisiblePetCount(player.getUniqueId()));
                }
                if (params.equalsIgnoreCase("pet_animation")) {
                    return petMgr.getConfig().getAnimationOrDefault(settings.getAnimation()).getDisplayName();
                }
                if (params.equalsIgnoreCase("pet_scale")) {
                    return df.format(settings.getScale());
                }
                if (params.equalsIgnoreCase("pet_enabled")) {
                    return String.valueOf(settings.isShowOwnPets());
                }
            }
        }

        // %royitems_statsinv_...%
        var statsInventoryManager = statManager != null ? statManager.getStatsInventoryManager() : null;
        if (params.startsWith("statsinv_") && statsInventoryManager != null) {
            String sub = params.substring(9);
            if (sub.startsWith("used_")) {
                String id = sub.substring(5);
                var data = statsInventoryManager.getCachedData(player.getUniqueId(), id);
                return data != null ? String.valueOf(data.getUsedSlotCount()) : "0";
            }
            if (sub.startsWith("max_")) {
                String id = sub.substring(4);
                var def = statsInventoryManager.getConfigManager().getDefinition(id);
                return def != null ? String.valueOf(def.getEffectiveMaxTotal()) : "0";
            }
            if (sub.startsWith("total_stat_")) {
                StatType st = StatType.fromKey(sub.substring(11));
                if (st != null) {
                    double sum = 0;
                    for (var def : statsInventoryManager.getConfigManager().getAllDefinitions().values()) {
                        var m = statsInventoryManager.computeBagStatContribution(player.getUniqueId(), def).get(st);
                        if (m != null) sum += m.getFlat();
                    }
                    return df.format(sum);
                }
            }
            if (sub.startsWith("stat_")) {
                String rest = sub.substring(5);
                for (var def : statsInventoryManager.getConfigManager().getAllDefinitions().values()) {
                    String prefix = def.getId() + "_";
                    if (rest.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)) {
                        StatType st = StatType.fromKey(rest.substring(prefix.length()));
                        if (st != null) {
                            var m = statsInventoryManager.computeBagStatContribution(player.getUniqueId(), def).get(st);
                            return df.format(m != null ? m.getFlat() : 0.0);
                        }
                    }
                }
            }
        }

        // %royitems_stat_<stat>%
        if (params.startsWith("stat_")) {
            String statKey = params.substring(5);
            StatType type = StatType.fromKey(statKey);
            if (type != null) {
                PlayerStatCache cache = statManager.getCache(player);
                return df.format(cache.calculateTotal(type, 0));
            }
        }

        // Hand item placeholders
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (pdcManager.isRoyItem(hand)) {
            ItemType type = pdcManager.getType(hand);
            String id = pdcManager.getId(hand);
            ItemDefinition def = registry.get(type, id);

            if (params.equalsIgnoreCase("hand_type")) {
                return type != null ? type.name() : "";
            }
            if (params.equalsIgnoreCase("hand_id")) {
                return id != null ? id : "";
            }
            if (params.equalsIgnoreCase("hand_name")) {
                return def != null && def.getName() != null ? def.getName() : id;
            }
            if (params.equalsIgnoreCase("hand_tier")) {
                return def != null && def.getItemTier() != null ? def.getItemTier() : "";
            }
            if (params.equalsIgnoreCase("hand_version")) {
                return String.valueOf(pdcManager.getVersion(hand));
            }
        }

        return null;
    }
}
