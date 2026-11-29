package com.github.orenaidaucac.royItems.skill.runtime;

import com.github.orenaidaucac.royItems.RoyItems;
import com.github.orenaidaucac.royItems.skill.model.EffectLineSpec;
import com.github.orenaidaucac.royItems.skill.model.SkillConfig;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Executes Tier 3 (Group C) dangerous mechanics (Command and World Modification).
 * Strictly disabled by default in {@code config.yml} unless explicitly enabled by an Admin.
 */
public final class MechanicTier3Handler {

    private final RoyItems plugin;
    private final SkillExecutor executor;
    private final SkillVariableStore variableStore;
    private final TemporaryBlockTracker tempBlockTracker;
    private final Set<String> warnedDisabled = ConcurrentHashMap.newKeySet();

    public MechanicTier3Handler(RoyItems plugin, SkillExecutor executor, SkillVariableStore variableStore, TemporaryBlockTracker tempBlockTracker) {
        this.plugin = plugin;
        this.executor = executor;
        this.variableStore = variableStore;
        this.tempBlockTracker = tempBlockTracker;
    }

    public void execute(String m, EffectLineSpec eff, SkillExecutionContext ctx, TargetResolver.TargetBatch batch, double power, SkillConfig cfg) {
        Player caster = ctx.getCaster();
        Map<String, String> p = eff.params();

        if ("command".equals(m)) {
            if (!cfg.enableCommandMechanic()) {
                warnOnce("command", "Mechanic 'command' is disabled by default. Enable custom-skills.dangerous-mechanics.command in config.yml to use it.");
                return;
            }
            String rawCmd = p.getOrDefault("command", p.getOrDefault("c", ""));
            if (rawCmd.isBlank()) return;
            String sanitized = sanitizeCommand(ctx.resolvePlaceholders(rawCmd, ctx.getPrimaryTarget(), variableStore));
            boolean asConsole = Boolean.parseBoolean(p.getOrDefault("asconsole", "true"));
            plugin.getPlatformScheduler().runGlobal(() -> {
                if (asConsole) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), sanitized);
                else if (caster.isOnline()) caster.performCommand(sanitized);
            });
            return;
        }

        if (!cfg.enableWorldModificationMechanics()) {
            warnOnce("worldmod", "World modification mechanic '" + m + "' is disabled by default. Enable custom-skills.dangerous-mechanics.world-modification in config.yml to use it.");
            return;
        }

        switch (m) {
            case "breakblock" -> {
                for (Location l : batch.locations()) {
                    Block b = l.getBlock();
                    if (canModifyBlock(caster, b)) {
                        plugin.getPlatformScheduler().runLocation(l, () -> b.breakNaturally(caster.getInventory().getItemInMainHand()));
                    }
                }
            }
            case "setblocktype" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", "STONE").toUpperCase(Locale.ROOT));
                if (mat == null || !mat.isBlock()) return;
                int dur = (int) executor.evalNumeric(eff, "duration", 0, ctx, null);
                BlockData data = mat.createBlockData();
                for (Location l : batch.locations()) {
                    Block b = l.getBlock();
                    if (!canModifyBlock(caster, b)) continue;
                    plugin.getPlatformScheduler().runLocation(l, () -> {
                        if (dur > 0) tempBlockTracker.setTemporaryBlock(l, data, dur);
                        else b.setBlockData(data, false);
                    });
                }
            }
            case "prison" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", "GLASS").toUpperCase(Locale.ROOT));
                if (mat == null || !mat.isBlock()) mat = Material.GLASS;
                int dur = (int) Math.max(20, executor.evalNumeric(eff, "duration", 100, ctx, null));
                BlockData data = mat.createBlockData();
                for (Entity e : batch.entities()) {
                    Location center = e.getLocation().getBlock().getLocation();
                    plugin.getPlatformScheduler().runLocation(center, () -> {
                        for (int dx = -1; dx <= 1; dx++) {
                            for (int dy = 0; dy <= 2; dy++) {
                                for (int dz = -1; dz <= 1; dz++) {
                                    if (Math.abs(dx) == 1 || Math.abs(dz) == 1 || dy == 2) {
                                        Block b = center.getBlock().getRelative(dx, dy, dz);
                                        if (b.getType().isAir() && canModifyBlock(caster, b)) {
                                            tempBlockTracker.setTemporaryBlock(b.getLocation(), data, dur);
                                        }
                                    }
                                }
                            }
                        }
                    });
                }
            }
            case "geyser", "spring" -> {
                double vy = executor.evalNumeric(eff, "velocity", 1.1, ctx, null);
                for (Entity e : batch.entities()) {
                    plugin.getPlatformScheduler().runEntityNowOrSchedule(e, () -> e.setVelocity(new Vector(0, vy, 0)));
                }
                for (Location l : batch.locations()) {
                    executor.spawnParticleOptimized(l, Particle.SPLASH, 20, 0.3, 1.0, 0.3, 0.1, null);
                }
            }
            case "blockwave", "blockdestabilize" -> {
                for (Location l : batch.locations()) {
                    Block b = l.getBlock();
                    if (canModifyBlock(caster, b) && b.getType().isSolid()) {
                        BlockData bd = b.getBlockData();
                        plugin.getPlatformScheduler().runLocation(l, () -> {
                            tempBlockTracker.setTemporaryBlock(l, Material.AIR.createBlockData(), 40);
                            FallingBlock fb = l.getWorld().spawnFallingBlock(l.clone().add(0.5, 0.1, 0.5), bd);
                            fb.setDropItem(false);
                            fb.setVelocity(new Vector(0, 0.45, 0));
                        });
                    }
                }
            }
            case "bonemeal" -> {
                for (Location l : batch.locations()) {
                    Block b = l.getBlock();
                    if (canModifyBlock(caster, b)) {
                        plugin.getPlatformScheduler().runLocation(l, () -> b.applyBoneMeal(BlockFace.UP));
                    }
                }
            }
            case "summonfallingblock" -> {
                Material mat = Material.matchMaterial(p.getOrDefault("material", "STONE").toUpperCase(Locale.ROOT));
                if (mat == null || !mat.isBlock()) return;
                BlockData bd = mat.createBlockData();
                for (Location l : batch.locations()) {
                    plugin.getPlatformScheduler().runLocation(l, () -> {
                        FallingBlock fb = l.getWorld().spawnFallingBlock(l, bd);
                        fb.setDropItem(false);
                    });
                }
            }
            case "summonareaeffectcloud" -> {
                int dur = (int) Math.max(20, executor.evalNumeric(eff, "duration", 100, ctx, null));
                float r = (float) executor.evalNumeric(eff, "radius", 3.0, ctx, null);
                PotionEffectType pet = MinecraftRegistryHelper.resolvePotion(p.getOrDefault("type", "POISON"));
                for (Location l : batch.locations()) {
                    plugin.getPlatformScheduler().runLocation(l, () -> l.getWorld().spawn(l, AreaEffectCloud.class, cloud -> {
                        cloud.setRadius(r);
                        cloud.setDuration(dur);
                        if (pet != null) cloud.addCustomEffect(new PotionEffect(pet, 60, 0), true);
                    }));
                }
            }
            case "weather" -> {
                String type = p.getOrDefault("type", "CLEAR").toUpperCase(Locale.ROOT);
                World w = caster.getWorld();
                plugin.getPlatformScheduler().runGlobal(() -> {
                    w.setStorm("RAIN".equals(type) || "STORM".equals(type) || "THUNDER".equals(type));
                    w.setThundering("THUNDER".equals(type));
                });
            }
            case "time" -> {
                long t = (long) executor.evalNumeric(eff, "time", 6000, ctx, null);
                World w = caster.getWorld();
                plugin.getPlatformScheduler().runGlobal(() -> w.setTime(t));
            }
            default -> {}
        }
    }

    private boolean canModifyBlock(Player caster, Block block) {
        if (caster == null || block == null) return false;
        if (plugin.getIntegrationManager() != null && plugin.getIntegrationManager().getWorldGuardHook() != null) {
            return plugin.getIntegrationManager().getWorldGuardHook().canUseItem(caster, block.getLocation());
        }
        return true;
    }

    private static String sanitizeCommand(String cmd) {
        // Strip leading slash and unsafe line breaks / command separators
        String s = cmd.replace('\r', ' ').replace('\n', ' ').trim();
        if (s.startsWith("/")) s = s.substring(1).trim();
        return s;
    }

    private void warnOnce(String key, String msg) {
        if (warnedDisabled.add(key)) {
            plugin.getLogger().warning("[CustomSkills] " + msg);
        }
    }
}
