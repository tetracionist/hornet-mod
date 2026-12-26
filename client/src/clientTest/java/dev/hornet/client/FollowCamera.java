package dev.hornet.client;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The fortress run's camera: a third pair of eyes that keeps both the player and Hornet in the picture. Every
 * tick it looks for a spot in the open that sees them both and drifts towards it; when walls come between, it
 * cuts to the new spot instead. Client thread only.
 */
public final class FollowCamera {
    private static Vec3 at, wasAt, focus, wasFocus;
    private static int blind;

    private FollowCamera() {
    }

    public static boolean active() {
        return at != null;
    }

    public static Vec3 position(float partial) {
        return wasAt.lerp(at, partial);
    }

    public static Vec3 focus(float partial) {
        return wasFocus.lerp(focus, partial);
    }

    static void stop() {
        at = null;
    }

    static void tick(LocalPlayer player, Entity hornet) {
        Vec3 his = player.getEyePosition();
        Vec3 hers = hornet == null || hornet.distanceTo(player) > 16 ? his : hornet.getEyePosition();
        Vec3 middle = his.lerp(hers, 0.5);
        Vec3 best = null;
        double bestScore = -1e9;
        for (int turn = 0; turn < 360; turn += 15) {
            for (int up = 10; up <= 50; up += 20) {
                double yaw = Math.toRadians(turn), pitch = Math.toRadians(up);
                Vec3 out = new Vec3(Math.cos(yaw) * Math.cos(pitch), Math.sin(pitch), Math.sin(yaw) * Math.cos(pitch));
                double wanted = 4 + his.distanceTo(hers) * 0.6;
                Vec3 spot = middle.add(out.scale(Math.max(1, clear(player, middle, middle.add(out.scale(wanted))) - 0.4)));
                double score = score(player, spot, his, hers, wanted);
                if (score > bestScore) {
                    bestScore = score;
                    best = spot;
                }
            }
        }
        if (at == null) {
            at = wasAt = best;
            focus = wasFocus = middle;
            return;
        }
        wasAt = at;
        wasFocus = focus;
        focus = focus.lerp(middle, 0.3);
        Vec3 next = at.lerp(best, 0.12);
        boolean sees = sees(player, next, his) && sees(player, next, hers) && sees(player, at, next);
        blind = sees ? 0 : blind + 1;
        if (blind > 8) {
            at = wasAt = best;
            focus = wasFocus = middle;
            blind = 0;
        } else if (sees(player, at, next)) {
            at = next;
        }
    }

    private static double score(LocalPlayer player, Vec3 spot, Vec3 his, Vec3 hers, double wanted) {
        double score = 0;
        if (sees(player, spot, his)) score += 10;
        if (sees(player, spot, hers)) score += 10;
        // Neither right in front of the lens, nor one hidden behind the other, nor too far apart for one picture.
        double near = Math.min(spot.distanceTo(his), spot.distanceTo(hers));
        score -= Math.max(0, 2.8 - near) * 4;
        double apart = Math.toDegrees(Math.acos(Math.clamp(
                his.subtract(spot).normalize().dot(hers.subtract(spot).normalize()), -1, 1)));
        if (his.distanceToSqr(hers) > 0.5) score -= Math.max(0, 14 - apart) * 0.3 + Math.max(0, apart - 50) * 0.3;
        score -= Math.abs(spot.distanceTo(his.lerp(hers, 0.5)) - wanted) * 0.4;
        // Stay on the same side unless another is clearly better.
        if (at != null) score -= Math.min(8, spot.distanceTo(at)) * 0.5;
        return score;
    }

    private static boolean sees(LocalPlayer player, Vec3 from, Vec3 to) {
        return clear(player, from, to) >= from.distanceTo(to) - 0.01;
    }

    /** How far one can go from one point towards another before the first block. */
    private static double clear(LocalPlayer player, Vec3 from, Vec3 to) {
        HitResult hit = player.level().clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.ANY, player));
        return hit.getType() == HitResult.Type.MISS ? from.distanceTo(to) : hit.getLocation().distanceTo(from);
    }
}
