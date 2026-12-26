package dev.hornet.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Picks a spot with a clear view of Hornet, of the player and of what she is fighting. For films only. */
public final class FortressCamera {
    /** Where to film from, or null for the game's own view. */
    public static Vec3 at;
    public static float yaw;
    public static float pitch;

    private static Vec3 look;
    private static double angle;
    private static double tilt = 25;
    private static double distance = 6;
    private static int beaten;

    private FortressCamera() {
    }

    static void tick(Minecraft client, Entity hornet, Entity foe) {
        if (client.player == null) return;
        Vec3 player = client.player.position().add(0, 1.3, 0);
        Vec3 her = hornet == null || hornet.distanceTo(client.player) > 24 ? player : hornet.position().add(0, 0.9, 0);
        Vec3 enemy = foe == null || foe.position().distanceTo(her) > 12 ? null : foe.getBoundingBox().getCenter();
        // Mostly at her, a little towards the player and her enemy.
        double towardsPlayer = her.distanceTo(player) < 9 ? 0.4 : 0.15;
        Vec3 focus = her.scale(1 - towardsPlayer).add(player.scale(towardsPlayer));
        if (enemy != null) focus = focus.scale(0.8).add(enemy.scale(0.2));
        boolean cut = look == null || look.distanceTo(focus) > 9;
        look = cut ? focus : look.lerp(focus, 0.25);

        double now = score(client, spot(angle, tilt, distance), her, player, enemy);
        double best = cut ? now - 50 : now;
        double bestAngle = angle;
        double bestTilt = tilt;
        double bestDistance = distance;
        for (int a = 0; a < 360; a += 20) {
            for (double t : new double[] {12, 28, 50}) {
                for (double d : new double[] {4, 6, 8}) {
                    double score = score(client, spot(a, t, d), her, player, enemy)
                            - Math.abs(Math.IEEEremainder(a - angle, 360)) / 90 + (d == 6 ? 0.5 : 0) - (t == 50 ? 1.5 : 0);
                    if (score <= best) continue;
                    best = score;
                    bestAngle = a;
                    bestTilt = t;
                    bestDistance = d;
                }
            }
        }
        // Hold a shot for a while: a clearly better one has to stay better for half a second.
        beaten = best > now + 2 ? beaten + 1 : 0;
        if (cut || now < 0 || beaten > 10 || now < 10 && beaten > 3) {
            angle = bestAngle;
            tilt = bestTilt;
            distance = bestDistance;
            beaten = 0;
        }
        Vec3 camera = spot(angle, tilt, distance);
        if (score(client, camera, her, player, enemy) < 0) {
            at = null; // nowhere to stand
            return;
        }
        Vec3 view = look.subtract(camera);
        yaw = (float) (Math.toDegrees(Math.atan2(view.z, view.x)) - 90);
        pitch = (float) -Math.toDegrees(Math.atan2(view.y, view.horizontalDistance()));
        at = camera;
    }

    private static Vec3 spot(double angle, double tilt, double distance) {
        double a = Math.toRadians(angle);
        double t = Math.toRadians(tilt);
        return look.add(Math.cos(a) * Math.cos(t) * distance, Math.sin(t) * distance, Math.sin(a) * Math.cos(t) * distance);
    }

    private static double score(Minecraft client, Vec3 camera, Vec3 her, Vec3 player, Vec3 enemy) {
        // The spot itself must be open and not hard against a wall.
        if (!client.level.noCollision(AABB.ofSize(camera, 0.4, 0.4, 0.4))) return -100;
        double score = 0;
        if (clear(client, camera, her)) score += 10;
        if (clear(client, camera, player) && offCentre(camera, player) < 36) score += 7;
        if (enemy != null && clear(client, camera, enemy) && offCentre(camera, enemy) < 38) score += 4;
        if (camera.distanceTo(player) < 1.8 || camera.distanceTo(her) < 2) score -= 6;
        return score;
    }

    private static boolean clear(Minecraft client, Vec3 from, Vec3 to) {
        return client.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE, client.player))
                .getType() == HitResult.Type.MISS;
    }

    private static double offCentre(Vec3 camera, Vec3 point) {
        double dot = look.subtract(camera).normalize().dot(point.subtract(camera).normalize());
        return Math.toDegrees(Math.acos(Math.clamp(dot, -1.0, 1.0)));
    }
}
