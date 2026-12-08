package com.github.orenaidaucac.royItems.pet;

import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.AnimationDefinition;
import com.github.orenaidaucac.royItems.pet.PetCosmeticConfig.BuiltInAnimation;

/**
 * Pure kinematic animation and multi-PET formation engine.
 * Computes smooth, non-overlapping 3D offsets, facing angles, and scale factors
 * across all 10 built-in patterns and player states (idle, walk, sprint, swim,
 * elytra, sneak, vehicle, sleep, skill reaction, and showcase).
 */
public final class PetAnimationEngine {

    public record PlayerMotionState(
            double x, double y, double z,
            float yaw,
            boolean moving,
            boolean sprinting,
            boolean sneaking,
            boolean swimming,
            boolean gliding,
            boolean inVehicle,
            boolean sleeping,
            boolean idleEmote,
            boolean skillReacting,
            boolean showcasing,
            double combatTargetYawOffset
    ) {}

    public record PoseResult(
            double worldX,
            double worldY,
            double worldZ,
            float yaw,
            float pitch,
            double effectiveScale
    ) {}

    private PetAnimationEngine() {}

    public static PoseResult computePose(AnimationDefinition anim,
                                         PlayerMotionState state,
                                         int petIndex,
                                         int totalPets,
                                         double petEffectiveScale,
                                         PlayerPetSettings.ShoulderSide shoulderSide,
                                         long tickCounter) {
        BuiltInAnimation pattern = anim != null && anim.getBuiltIn() != null
                ? anim.getBuiltIn()
                : BuiltInAnimation.SHOULDER_FLOAT;

        double t = (tickCounter / 20.0) * (anim != null ? anim.getSpeed() : 1.0);
        double radYaw = Math.toRadians(state.yaw());
        // Forward unit vector in Minecraft coordinates
        double fwdX = -Math.sin(radYaw);
        double fwdZ = Math.cos(radYaw);
        // Right unit vector
        double rightX = -fwdZ;
        double rightZ = fwdX;

        double sideSign = (shoulderSide == PlayerPetSettings.ShoulderSide.LEFT) ? -1.0 : 1.0;

        double heightAdjust = 0.0;
        if (state.sneaking()) heightAdjust -= 0.32;
        if (state.swimming() || state.gliding()) heightAdjust -= 0.45;
        if (state.inVehicle()) heightAdjust -= 0.25;
        if (state.sleeping()) heightAdjust -= 0.90;

        double baseH = (anim != null ? anim.getHeight() : 1.35) + heightAdjust;
        double baseRadius = Math.max(0.5, anim != null ? anim.getRadius() : 1.0);
        double bobAmp = anim != null ? anim.getBobAmplitude() : 0.08;
        double spacing = Math.max(0.45, (anim != null ? anim.getSpacing() : 0.85) * Math.max(0.75, petEffectiveScale));

        // Ensure multi-PET rings expand slightly so scaled PETs never collide
        double groupRadius = baseRadius + Math.max(0, totalPets - 1) * (0.18 * Math.max(0.7, petEffectiveScale));
        double phase = totalPets > 0 ? (2.0 * Math.PI * petIndex) / totalPets : 0.0;

        double offX = 0.0;
        double offY = baseH;
        double offZ = 0.0;
        float petYaw = state.yaw();
        float petPitch = 0.0f;

        switch (pattern) {
            case SHOULDER_FLOAT -> {
                double spreadAngle = (totalPets <= 1)
                        ? 0.0
                        : ((petIndex - (totalPets - 1) / 2.0) * 0.48);
                double lateral = sideSign * (0.72 + Math.max(0, totalPets - 1) * 0.14 * petEffectiveScale);
                double localRight = lateral * Math.cos(spreadAngle) - (petIndex * 0.15 * sideSign);
                double localFwd = -0.15 - Math.abs(petIndex) * 0.22 * spacing;
                offX = rightX * localRight + fwdX * localFwd;
                offZ = rightZ * localRight + fwdZ * localFwd;
                offY = baseH + Math.sin(t * 2.4 + petIndex * 0.9) * bobAmp;
                petPitch = (float) (Math.sin(t * 1.8 + petIndex) * 6.0);
            }
            case HALO_SPIN -> {
                double angle = t * 1.3 + phase;
                double haloR = Math.max(0.55, 0.55 + Math.max(0, totalPets - 1) * 0.14 * petEffectiveScale);
                offX = Math.cos(angle) * haloR;
                offZ = Math.sin(angle) * haloR;
                offY = baseH + Math.sin(t * 2.0 + phase) * (bobAmp * 0.6);
                petYaw = (float) Math.toDegrees(Math.atan2(-offX, offZ));
            }
            case ORBIT -> {
                double angle = t * 1.6 + phase;
                offX = Math.cos(angle) * groupRadius;
                offZ = Math.sin(angle) * groupRadius;
                offY = baseH + Math.sin(t * 2.5 + phase) * bobAmp;
                petYaw = (float) Math.toDegrees(Math.atan2(-Math.sin(angle), Math.cos(angle)));
            }
            case LOYAL_TRAIL -> {
                double dist = (anim != null ? anim.getFollowDistance() : 1.25) + 0.35;
                double arcSpread = totalPets <= 1 ? 0.0 : (petIndex - (totalPets - 1) / 2.0) * spacing;
                double sway = Math.sin(t * 2.2 + petIndex) * (state.moving() ? 0.12 : 0.05);
                offX = -fwdX * dist + rightX * (arcSpread + sway);
                offZ = -fwdZ * dist + rightZ * (arcSpread + sway);
                offY = baseH + Math.sin(t * 2.8 + petIndex) * (state.moving() ? bobAmp * 1.4 : bobAmp);
            }
            case SPIRAL -> {
                double angle = t * 2.0 + phase;
                double wave = (Math.sin(t * 1.4 + phase) + 1.0) * 0.5;
                offX = Math.cos(angle) * groupRadius;
                offZ = Math.sin(angle) * groupRadius;
                offY = (baseH - 0.35) + wave * 1.15;
                petYaw = (float) Math.toDegrees(Math.atan2(-Math.sin(angle), Math.cos(angle)));
            }
            case FIGURE_EIGHT -> {
                double angle = t * 1.5 + phase;
                double rx = groupRadius * 1.15;
                double rz = groupRadius * 0.75;
                double localRight = Math.sin(angle) * rx;
                double localFwd = Math.sin(2.0 * angle) * (rz * 0.65);
                offX = rightX * localRight + fwdX * localFwd;
                offZ = rightZ * localRight + fwdZ * localFwd;
                offY = baseH + Math.cos(angle) * bobAmp;
                petYaw = (float) Math.toDegrees(Math.atan2(-offX, offZ));
            }
            case WING_FORMATION -> {
                int pairIdx = petIndex / 2;
                double wingSide = (petIndex % 2 == 0) ? 1.0 : -1.0;
                double flap = Math.sin(t * (state.moving() ? 4.2 : 2.1) + pairIdx * 0.4)
                        * (state.moving() ? 0.24 : 0.10);
                double span = baseRadius + pairIdx * (0.45 * spacing);
                double back = -0.45 - pairIdx * 0.25;
                offX = rightX * (wingSide * span) + fwdX * back;
                offZ = rightZ * (wingSide * span) + fwdZ * back;
                offY = baseH + flap + pairIdx * 0.18;
                petYaw = state.yaw() + (float) (wingSide * 18.0);
            }
            case FLUTTER -> {
                double angle = t * 1.9 + phase;
                double flutter = Math.sin(t * 5.0 + petIndex * 1.3) * 0.16;
                double localRight = sideSign * 0.75 + Math.cos(angle) * 0.42;
                double localFwd = Math.sin(angle * 1.3) * 0.42 - (petIndex * 0.22);
                offX = rightX * localRight + fwdX * localFwd;
                offZ = rightZ * localRight + fwdZ * localFwd;
                offY = baseH + flutter + Math.sin(t * 2.2 + petIndex) * bobAmp;
                petPitch = (float) (Math.cos(t * 4.5 + petIndex) * 12.0);
            }
            case HOP_COMPANION -> {
                double dist = anim != null ? anim.getFollowDistance() : 1.25;
                double arcSpread = totalPets <= 1 ? 0.0 : (petIndex - (totalPets - 1) / 2.0) * spacing;
                double hop = state.moving()
                        ? Math.abs(Math.sin(t * 3.8 + petIndex * 0.8)) * (anim != null ? anim.getHopHeight() : 0.45)
                        : Math.sin(t * 1.3 + petIndex) * 0.04;
                offX = -fwdX * dist + rightX * arcSpread;
                offZ = -fwdZ * dist + rightZ * arcSpread;
                offY = (baseH - 0.35) + hop;
            }
            case CONVOY_CHAIN -> {
                double stepDist = (anim != null ? anim.getFollowDistance() : 1.15) + petIndex * spacing;
                double snake = Math.sin(t * 2.6 - petIndex * 0.75) * (state.moving() ? 0.28 : 0.08);
                offX = -fwdX * stepDist + rightX * snake;
                offZ = -fwdZ * stepDist + rightZ * snake;
                offY = baseH + Math.sin(t * 2.4 - petIndex * 0.6) * bobAmp;
            }
        }

        // Creative Proposal #2: Idle emote (gentle sleep droop or look at combat target)
        if (state.idleEmote() && !state.moving()) {
            offY -= 0.08 + Math.abs(Math.sin(t * 0.7)) * 0.05;
            petPitch += 14.0f;
            if (Math.abs(state.combatTargetYawOffset()) > 0.01) {
                petYaw = (float) state.combatTargetYawOffset();
            }
        }

        // Creative Proposal #1: Skill reaction (hop + quick spin!)
        if (state.skillReacting()) {
            offY += Math.abs(Math.sin((tickCounter % 12) * 0.5)) * 0.45;
            petYaw += (tickCounter * 36.0f) % 360.0f;
        }

        // Creative Proposal #5: Showcase pose (elevated front spin)
        if (state.showcasing()) {
            double showAngle = (tickCounter * 0.18) + phase;
            offX = fwdX * 1.45 + rightX * Math.sin(showAngle) * 0.55;
            offZ = fwdZ * 1.45 + rightZ * Math.sin(showAngle) * 0.55;
            offY = baseH + 0.45 + Math.sin(tickCounter * 0.25) * 0.15;
            petYaw = (state.yaw() + 180.0f) + (float) ((tickCounter * 12.0) % 360.0);
        }

        return new PoseResult(
                state.x() + offX,
                state.y() + offY,
                state.z() + offZ,
                petYaw,
                petPitch,
                petEffectiveScale
        );
    }
}
