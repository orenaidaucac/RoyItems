package com.github.orenaidaucac.royItems.skill.runtime;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Canonical registry of all supported mechanics (Tier 1, Tier 2, Tier 3),
 * their MythicMobs aliases, and explicitly unsupported mob/furniture/premium mechanics.
 */
public final class MechanicCatalog {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("dmg", "damage"),
            Map.entry("percentdmg", "percentdamage"),
            Map.entry("basedmg", "basedamage"),
            Map.entry("modifydmg", "modifydamage"),
            Map.entry("h", "heal"),
            Map.entry("pot", "potion"),
            Map.entry("msg", "message"),
            Map.entry("actionmessage", "sendactionmessage"),
            Map.entry("actionbar", "sendactionmessage"),
            Map.entry("title", "sendtitle"),
            Map.entry("toast", "sendtoast"),
            Map.entry("jsonmsg", "jsonmessage"),
            Map.entry("randommsg", "randommessage"),
            Map.entry("sfx", "sound"),
            Map.entry("p", "particle"),
            Map.entry("pline", "particleline"),
            Map.entry("pring", "particlering"),
            Map.entry("psphere", "particlesphere"),
            Map.entry("pbox", "particlebox"),
            Map.entry("porbital", "particleorbital"),
            Map.entry("ptornado", "particletornado"),
            Map.entry("pequation", "particleequation"),
            Map.entry("plinehelix", "particlelinehelix"),
            Map.entry("plinering", "particlelinering"),
            Map.entry("setvar", "setvariable"),
            Map.entry("varadd", "variableadd"),
            Map.entry("varsub", "variablesubtract"),
            Map.entry("varmath", "variablemath"),
            Map.entry("varunset", "variableunset"),
            Map.entry("setvarloc", "setvariablelocation"),
            Map.entry("varmove", "variablemove"),
            Map.entry("tp", "teleport"),
            Map.entry("tpto", "teleportto"),
            Map.entry("tpin", "teleportin"),
            Map.entry("tpy", "teleporty"),
            Map.entry("vel", "velocity"),
            Map.entry("dirvel", "directionalvelocity"),
            Map.entry("cancelevent", "cancelevent"),
            Map.entry("cancelskill", "cancelskill"),
            Map.entry("cmd", "command"),
            Map.entry("givemoney", "currencygive"),
            Map.entry("takemoney", "currencytake"),
            Map.entry("giveexp", "giveexperiencelevels"),
            Map.entry("takeexp", "takeexperiencelevels"),
            Map.entry("mmskills", "mythicmobskills")
    );

    public static final Set<String> TIER_1 = Set.of(
            "damage", "percentdamage", "basedamage", "modifydamage",
            "heal", "healpercent", "sethealth", "shield", "shieldpercent", "feed",
            "potion", "potionclear", "ignite", "extinguish", "freeze", "glow", "setnodamageticks",
            "velocity", "directionalvelocity", "leap", "lunge", "propel", "pull", "forcepull",
            "throw", "jump", "disengage", "teleport", "teleportto", "teleportin", "teleporty", "swap",
            "message", "sendactionmessage", "sendtitle", "sendtoast", "jsonmessage", "randommessage",
            "sound", "stopsound", "particle", "particleline", "particlering", "particlesphere", "particlebox",
            "smoke", "flames", "firework", "lightning", "fakelightning", "explosion", "fakeexplosion",
            "skill", "randomskill", "mythicmobskills", "delay", "cancelskill", "cancelevent", "wait",
            "setvariable", "variableadd", "variablesubtract", "variablemath", "variableunset"
    );

    public static final Set<String> TIER_2 = Set.of(
            "particleorbital", "particletornado", "particleequation", "particlelinehelix", "particlelinering",
            "atom", "smokeswirl", "guardianbeam", "enderbeam", "blackscreen", "bloodyscreen",
            "recoil", "spin", "look", "setrotation",
            "variableskill", "foreach", "foreachvalue", "switch", "chain",
            "missile", "projectile", "orbital", "totem", "slash", "polygon", "beam", "aura", "terminable",
            "sudoskill", "globalcooldown", "setskillcooldown", "setvariablelocation", "variablemove",
            "stun", "fear", "hide", "showentity", "setspeed", "attribute", "attributemodifier", "setgravity",
            "shootfireball", "shootpotion", "shootskull", "shootshulkerbullet",
            "giveitem", "takeitem", "removehelditem", "consumeslot", "setmaterialcooldown",
            "giveexperiencelevels", "takeexperiencelevels", "clearexperience", "clearexperiencelevels",
            "currencygive", "currencytake", "setscore", "modifyscore", "addtag", "removetag",
            "consume"
    );

    public static final Set<String> TIER_3_COMMAND = Set.of("command");

    public static final Set<String> TIER_3_WORLD = Set.of(
            "breakblock", "setblocktype", "blockwave", "blockdestabilize",
            "geyser", "spring", "prison", "bonemeal",
            "summonfallingblock", "summonareaeffectcloud", "weather", "time"
    );

    private MechanicCatalog() {}

    public static String canonicalize(String raw) {
        if (raw == null) return "";
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        return ALIASES.getOrDefault(lower, lower);
    }

    public static int getTier(String canonical) {
        if (TIER_1.contains(canonical)) return 1;
        if (TIER_2.contains(canonical)) return 2;
        if (TIER_3_COMMAND.contains(canonical) || TIER_3_WORLD.contains(canonical)) return 3;
        return 0;
    }

    public static boolean isSupported(String raw) {
        return getTier(canonicalize(raw)) > 0;
    }
}
