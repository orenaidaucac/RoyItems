package com.github.orenaidaucac.royItems.statsinv;

import com.github.orenaidaucac.royItems.item.ItemBuilder;
import com.github.orenaidaucac.royItems.item.ItemDefinition;
import com.github.orenaidaucac.royItems.item.ItemPDCManager;
import com.github.orenaidaucac.royItems.item.ItemRegistry;
import com.github.orenaidaucac.royItems.item.ItemType;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import org.bukkit.inventory.ItemStack;

import java.lang.reflect.Type;
import java.util.*;

/**
 * Shared serialization helper for {@code stats-inventories}: stores human-readable
 * {@code type}, {@code id}, and {@code amount} alongside full Base64 item bytes
 * ({@link ItemStack#serializeAsBytes()}) so expiration, slotted gems, enchants, and
 * custom PDC/lore survive 100% intact across YAML, SQLite, and MySQL.
 */
public final class StatsInventorySerialization {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final Type PAYLOAD_TYPE = new TypeToken<SqlPayload>() {}.getType();

    private StatsInventorySerialization() {}

    public static class SlotRecord {
        public String type;
        public String id;
        public int amount;
        public String data;
    }

    public static class SqlPayload {
        public List<Integer> unlockedSlots = new ArrayList<>();
        public Map<Integer, SlotRecord> slots = new LinkedHashMap<>();
    }

    public static SlotRecord encodeSlot(ItemStack item, ItemPDCManager pdc) {
        if (item == null || item.getType().isAir()) return null;
        SlotRecord rec = new SlotRecord();
        if (pdc != null && pdc.isRoyItem(item)) {
            ItemType t = pdc.getType(item);
            String id = pdc.getId(item);
            rec.type = t != null ? t.name() : item.getType().name();
            rec.id = id != null ? id : "";
        } else {
            rec.type = item.getType().name();
            rec.id = "";
        }
        rec.amount = item.getAmount();
        rec.data = ItemPDCManager.serializeItemToBase64(item);
        return rec;
    }

    public static ItemStack decodeSlot(SlotRecord rec, ItemRegistry registry, ItemBuilder builder) {
        if (rec == null) return null;
        if (rec.data != null && !rec.data.isBlank()) {
            ItemStack restored = ItemPDCManager.deserializeItemFromBase64(rec.data);
            if (restored != null && !restored.getType().isAir()) {
                return restored;
            }
        }
        // Fallback reconstruction from TYPE, ID, AMOUNT if raw bytes are absent
        if (registry != null && builder != null && rec.type != null && rec.id != null && !rec.id.isBlank()) {
            try {
                ItemType t = ItemType.valueOf(rec.type.toUpperCase(Locale.ROOT));
                ItemDefinition def = registry.get(t, rec.id);
                if (def != null) {
                    return builder.build(def, Math.max(1, rec.amount));
                }
            } catch (IllegalArgumentException ignored) {}
        }
        return null;
    }

    public static String toJsonPayload(StatsInventoryData data, ItemPDCManager pdc) {
        SqlPayload payload = new SqlPayload();
        payload.unlockedSlots.addAll(data.snapshotUnlockedSlots());
        for (Map.Entry<Integer, ItemStack> e : data.snapshotItems().entrySet()) {
            SlotRecord rec = encodeSlot(e.getValue(), pdc);
            if (rec != null) {
                payload.slots.put(e.getKey(), rec);
            }
        }
        return GSON.toJson(payload, PAYLOAD_TYPE);
    }

    public static void applyJsonPayload(String json, StatsInventoryData target, ItemRegistry registry, ItemBuilder builder) {
        if (json == null || json.isBlank() || target == null) return;
        SqlPayload payload = GSON.fromJson(json, PAYLOAD_TYPE);
        if (payload == null) return;
        if (payload.unlockedSlots != null) {
            for (Integer slot : payload.unlockedSlots) {
                if (slot != null) target.getUnlockedSlots().add(slot);
            }
        }
        if (payload.slots != null) {
            for (Map.Entry<Integer, SlotRecord> e : payload.slots.entrySet()) {
                if (e.getKey() == null) continue;
                ItemStack item = decodeSlot(e.getValue(), registry, builder);
                if (item != null && !item.getType().isAir()) {
                    target.getItems().put(e.getKey(), item);
                }
            }
        }
        target.setDirty(false);
    }
}
