package com.github.orenaidaucac.royItems.skill.model;

import java.util.Locale;
import java.util.Map;

/**
 * Supported item skill triggers based on MythicCrucible / MythicMobs specifications.
 */
public enum SkillTriggerType {
    // Combat
    ON_ATTACK(true, false, false),
    ON_DAMAGED(true, false, false),
    ON_KILL(false, false, false),
    ON_KILL_PLAYER(false, false, false),
    ON_DEATH(true, false, false),
    ON_BOW_HIT(true, false, false),
    ON_SHOOT(true, false, false),
    ON_PROJECTILE_THROW(true, false, false),

    // Item Usage
    ON_USE(true, false, false),
    ON_RIGHT_CLICK(true, false, false),
    ON_SWING(true, false, false),
    ON_INTERACT(true, false, false),
    ON_CONSUME(true, false, false),
    ON_CANCEL_USE(false, false, false),
    ON_BREAK(true, false, false),
    ON_POTION_SPLASH(true, false, false),

    // Equipment & State
    ON_EQUIP(false, false, false),
    ON_UN_EQUIP(false, false, false),
    ON_HOLD(false, false, false),
    ON_UN_HELD(false, false, false),
    ON_CROUCH(true, false, false),
    ON_UN_CROUCH(true, false, false),
    ON_JUMP(true, true, false),
    ON_SPAWN(false, false, false),
    ON_RESPAWN(false, false, false),
    ON_JOIN(false, false, false),
    ON_TIMER(false, false, false),

    // Inventory & World
    ON_ITEM_DROP(true, false, false),
    ON_ITEM_PICKUP(true, false, false),
    ON_PICKUP(true, false, false),
    ON_START_DESTROY_BLOCK(true, false, false),
    ON_STOP_DESTROY_BLOCK(false, false, false),

    // Keybinds
    ON_PRESS_F(true, false, false),
    ON_PRESS_F_HAND(true, false, false),
    ON_PRESS_F_OFFHAND(true, false, false),
    ON_PRESS_Q(false, false, true),
    ON_PRESS_CTRL_Q(false, false, true),

    // Fishing (Tier 2)
    ON_FISH(true, false, false),
    ON_FISH_BITE(true, false, false),
    ON_FISH_CATCH(true, false, false),
    ON_FISH_GRAB(true, false, false),
    ON_FISH_GROUND(true, false, false),
    ON_FISH_REEL(true, false, false),
    ON_FISH_FAIL(true, false, false);

    private final boolean cancellable;
    private final boolean paperRequired;
    private final boolean protocolLibRequired;

    SkillTriggerType(boolean cancellable, boolean paperRequired, boolean protocolLibRequired) {
        this.cancellable = cancellable;
        this.paperRequired = paperRequired;
        this.protocolLibRequired = protocolLibRequired;
    }

    public boolean isCancellable() { return cancellable; }
    public boolean isPaperRequired() { return paperRequired; }
    public boolean isProtocolLibRequired() { return protocolLibRequired; }

    private static final Map<String, SkillTriggerType> ALIASES = Map.ofEntries(
            Map.entry("onattack", ON_ATTACK),
            Map.entry("onhit", ON_ATTACK),
            Map.entry("ondamaged", ON_DAMAGED),
            Map.entry("onhurt", ON_DAMAGED),
            Map.entry("onkill", ON_KILL),
            Map.entry("onkillplayer", ON_KILL_PLAYER),
            Map.entry("ondeath", ON_DEATH),
            Map.entry("onbowhit", ON_BOW_HIT),
            Map.entry("onshoot", ON_SHOOT),
            Map.entry("onprojectilethrow", ON_PROJECTILE_THROW),
            Map.entry("onuse", ON_USE),
            Map.entry("onrightclick", ON_RIGHT_CLICK),
            Map.entry("onswing", ON_SWING),
            Map.entry("onleftclick", ON_SWING),
            Map.entry("oninteract", ON_INTERACT),
            Map.entry("onconsume", ON_CONSUME),
            Map.entry("oncanceluse", ON_CANCEL_USE),
            Map.entry("onbreak", ON_BREAK),
            Map.entry("onpotionsplash", ON_POTION_SPLASH),
            Map.entry("onequip", ON_EQUIP),
            Map.entry("onunequip", ON_UN_EQUIP),
            Map.entry("onhold", ON_HOLD),
            Map.entry("onunheld", ON_UN_HELD),
            Map.entry("oncrouch", ON_CROUCH),
            Map.entry("onuncrouch", ON_UN_CROUCH),
            Map.entry("onjump", ON_JUMP),
            Map.entry("onspawn", ON_SPAWN),
            Map.entry("onrespawn", ON_RESPAWN),
            Map.entry("onjoin", ON_JOIN),
            Map.entry("ontimer", ON_TIMER),
            Map.entry("onitemdrop", ON_ITEM_DROP),
            Map.entry("onitempickup", ON_ITEM_PICKUP),
            Map.entry("onpickup", ON_PICKUP),
            Map.entry("onstartdestroyblock", ON_START_DESTROY_BLOCK),
            Map.entry("onstopdestroyblock", ON_STOP_DESTROY_BLOCK),
            Map.entry("onpressf", ON_PRESS_F),
            Map.entry("onpressf_hand", ON_PRESS_F_HAND),
            Map.entry("onpressf_offhand", ON_PRESS_F_OFFHAND),
            Map.entry("onpressq", ON_PRESS_Q),
            Map.entry("onpressctrlq", ON_PRESS_CTRL_Q),
            Map.entry("onfish", ON_FISH),
            Map.entry("onfishbite", ON_FISH_BITE),
            Map.entry("onfishcatch", ON_FISH_CATCH),
            Map.entry("onfishgrab", ON_FISH_GRAB),
            Map.entry("onfishground", ON_FISH_GROUND),
            Map.entry("onfishreel", ON_FISH_REEL),
            Map.entry("onfishfail", ON_FISH_FAIL)
    );

    public static SkillTriggerType fromName(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String key = raw.trim();
        if (key.startsWith("~")) key = key.substring(1).trim();
        return ALIASES.get(key.toLowerCase(Locale.ROOT));
    }
}
