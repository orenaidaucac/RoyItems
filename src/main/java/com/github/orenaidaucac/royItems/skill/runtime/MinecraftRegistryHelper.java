package com.github.orenaidaucac.royItems.skill.runtime;

import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.EntityType;
import org.bukkit.potion.PotionEffectType;

import java.util.Locale;
import java.util.Map;

/**
 * Normalizes legacy and modern Minecraft 1.21+ names for Sound, Particle,
 * PotionEffectType, Attribute, and EntityType at skill load time.
 */
public final class MinecraftRegistryHelper {

    private static final Map<String, String> PARTICLE_ALIASES = Map.ofEntries(
            Map.entry("explosion_normal", "poof"),
            Map.entry("explosion_large", "explosion"),
            Map.entry("explosion_huge", "explosion_emitter"),
            Map.entry("fireworks_spark", "firework"),
            Map.entry("water_bubble", "bubble"),
            Map.entry("water_splash", "splash"),
            Map.entry("water_wake", "fishing"),
            Map.entry("suspended", "underwater"),
            Map.entry("crit_magic", "enchanted_hit"),
            Map.entry("smoke_normal", "smoke"),
            Map.entry("smoke_large", "large_smoke"),
            Map.entry("spell", "effect"),
            Map.entry("spell_instant", "instant_effect"),
            Map.entry("spell_mob", "entity_effect"),
            Map.entry("spell_witch", "witch"),
            Map.entry("drip_water", "dripping_water"),
            Map.entry("drip_lava", "dripping_lava"),
            Map.entry("villager_angry", "angry_villager"),
            Map.entry("villager_happy", "happy_villager"),
            Map.entry("town_aura", "mycelium"),
            Map.entry("enchantment_table", "enchant"),
            Map.entry("redstone", "dust"),
            Map.entry("snowball", "item_snowball"),
            Map.entry("slime", "item_slime"),
            Map.entry("totem", "totem_of_undying")
    );

    private static final Map<String, String> POTION_ALIASES = Map.ofEntries(
            Map.entry("increase_damage", "strength"),
            Map.entry("damage_resistance", "resistance"),
            Map.entry("fast_digging", "haste"),
            Map.entry("slow_digging", "mining_fatigue"),
            Map.entry("slow", "slowness"),
            Map.entry("heal", "instant_health"),
            Map.entry("harm", "instant_damage"),
            Map.entry("jump", "jump_boost"),
            Map.entry("confusion", "nausea")
    );

    private static final Map<String, String> ATTRIBUTE_ALIASES = Map.ofEntries(
            Map.entry("generic_attack_damage", "attack_damage"),
            Map.entry("generic_max_health", "max_health"),
            Map.entry("generic_attack_speed", "attack_speed"),
            Map.entry("generic_movement_speed", "movement_speed"),
            Map.entry("generic_armor", "armor"),
            Map.entry("generic_armor_toughness", "armor_toughness"),
            Map.entry("generic_knockback_resistance", "knockback_resistance"),
            Map.entry("generic_scale", "scale")
    );

    private MinecraftRegistryHelper() {}

    public static Particle resolveParticle(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String norm = normalizeKey(raw);
        norm = PARTICLE_ALIASES.getOrDefault(norm, norm);
        NamespacedKey key = NamespacedKey.minecraft(norm);
        Particle p = Registry.PARTICLE_TYPE.get(key);
        if (p != null) return p;
        try {
            return Particle.valueOf(raw.trim().toUpperCase(Locale.ROOT).replace('.', '_'));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static Sound resolveSound(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.startsWith("minecraft:")) lower = lower.substring(10);
        String dotted = lower.replace('_', '.');
        Sound byDot = Registry.SOUNDS.get(NamespacedKey.minecraft(dotted));
        if (byDot != null) return byDot;
        Sound byRaw = Registry.SOUNDS.get(NamespacedKey.minecraft(lower));
        if (byRaw != null) return byRaw;
        // Try enum lookup for legacy enum names like ENTITY_PLAYER_LEVELUP
        try {
            return Sound.valueOf(raw.trim().toUpperCase(Locale.ROOT).replace('.', '_'));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static PotionEffectType resolvePotion(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String norm = normalizeKey(raw);
        norm = POTION_ALIASES.getOrDefault(norm, norm);
        PotionEffectType byReg = Registry.EFFECT.get(NamespacedKey.minecraft(norm));
        if (byReg != null) return byReg;
        return PotionEffectType.getByName(raw.trim().toUpperCase(Locale.ROOT));
    }

    public static Attribute resolveAttribute(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String norm = normalizeKey(raw);
        norm = ATTRIBUTE_ALIASES.getOrDefault(norm, norm);
        return Registry.ATTRIBUTE.get(NamespacedKey.minecraft(norm));
    }

    public static EntityType resolveEntityType(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String norm = normalizeKey(raw);
        EntityType byReg = Registry.ENTITY_TYPE.get(NamespacedKey.minecraft(norm));
        if (byReg != null) return byReg;
        try {
            return EntityType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static String normalizeKey(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) s = s.substring(10);
        return s.replace('.', '_').replace('-', '_');
    }
}
