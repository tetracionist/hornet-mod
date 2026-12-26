package dev.hornet;

import com.mojang.math.Transformation;
import dev.hornet.core.Pose;
import dev.hornet.core.Rig;
import dev.hornet.core.Skill;
import dev.hornet.mixin.DisplayAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Her body in the custom look: one item display per part of the rig, each showing a model from the
 * resource pack. The parts ride the invisible skeleton, so the game moves them with her, and every
 * couple of ticks this class gives each one a new pose that clients glide towards.
 */
final class HornetModel {
    private static final int SLASH_TICKS = 6;

    private final Mob mob;
    private final Rig rig;
    private final List<Display.ItemDisplay> parts = new ArrayList<>();
    private final List<Pose.Placed> shown = new ArrayList<>();
    private Vec3 lastPosition;
    private float lastYaw;
    private float walkPhase;
    private float speed;
    private int slash = -1;
    private int age;

    HornetModel(Mob mob, Rig rig) {
        this.mob = mob;
        this.rig = rig;
        this.lastPosition = mob.position();
    }

    /** The parts riding this mob, in the order they were mounted. */
    static List<Display.ItemDisplay> partsOn(Entity mob) {
        List<Display.ItemDisplay> found = new ArrayList<>();
        for (Entity passenger : mob.getPassengers()) {
            if (passenger instanceof Display.ItemDisplay display && display.hasAttached(HornetMod.PART)) found.add(display);
        }
        return found;
    }

    /** Starts the needle's slash animation. */
    void slash() {
        slash = 0;
    }

    void tick(Skill cast, int castTick) {
        if (!intact()) rebuild();
        age++;
        Vec3 position = mob.position();
        float walked = (float) Math.hypot(position.x - lastPosition.x, position.z - lastPosition.z);
        lastPosition = position;
        speed += (walked - speed) * 0.5f;
        if (mob.onGround()) walkPhase += walked * 3.2f;
        float bodyYaw = mob.getVisualRotationYInDegrees();
        float progress = slash < 0 ? -1 : slash / (float) SLASH_TICKS;
        if (slash >= 0 && ++slash > SLASH_TICKS) slash = -1;

        // Twice as often while something is happening; at rest only the cloak sways.
        boolean busy = walked > 0.003f || !mob.onGround() || cast != null || progress >= 0
                || Math.abs(Mth.wrapDegrees(bodyYaw - lastYaw)) > 0.5f;
        lastYaw = bodyYaw;
        int every = busy ? 2 : 5;
        boolean first = shown.isEmpty();
        if (!first && age % every != 0) return;

        // Freshly made parts only get their place on her when the game next moves her riders.
        float rideHeight = rideHeight();
        if (rideHeight < 0.01f) return;
        Pose.Input input = new Pose.Input(bodyYaw, Mth.wrapDegrees(mob.getYHeadRot() - bodyYaw), mob.getXRot(),
                walkPhase, speed, (float) mob.getDeltaMovement().y, mob.onGround(), progress, cast, castTick, age, 0);
        show(Pose.of(rig, input, rideHeight), first ? 0 : every);
    }

    /** She has died: the parts shrink away while the game plays the skeleton's death. */
    void collapse() {
        if (!intact()) return;
        Pose.Input input = new Pose.Input(lastYaw, 0, 30, walkPhase, 0, 0, true, -1, null, 0, age, 1);
        show(Pose.of(rig, input, rideHeight()), 15);
    }

    /** She is gone for good. Deferred by a tick because the game is in the middle of removing her. */
    void discardLater() {
        HornetMod.discardLater(parts);
        parts.clear();
        shown.clear();
    }

    private float rideHeight() {
        return (float) (parts.get(0).getY() - mob.getY());
    }

    private void show(List<Pose.Placed> pose, int glideTicks) {
        for (int i = 0; i < pose.size(); i++) {
            Pose.Placed now = pose.get(i);
            if (i < shown.size() && same(shown.get(i), now)) continue;
            Display.ItemDisplay part = parts.get(i);
            DisplayAccessor display = (DisplayAccessor) part;
            display.hornet$setInterpolationDuration(glideTicks);
            display.hornet$setTransformation(new Transformation(now.translation(), now.rotation(),
                    new Vector3f(now.scale()), new Quaternionf()));
            part.getEntityData().set(DisplayAccessor.hornet$interpolationStart(), 0, true);
            if (i < shown.size()) shown.set(i, now);
            else shown.add(now);
        }
    }

    private static boolean same(Pose.Placed a, Pose.Placed b) {
        return a.scale() == b.scale() && a.translation().distanceSquared(b.translation()) < 1e-6f
                && Math.abs(a.rotation().dot(b.rotation())) > 0.99999f;
    }

    private boolean intact() {
        if (parts.size() != rig.parts().size()) return false;
        for (Display.ItemDisplay part : parts) {
            if (!part.isAlive() || part.getVehicle() != mob) return false;
        }
        return true;
    }

    /** Takes over the parts saved with her, or makes new ones if any are missing. */
    private void rebuild() {
        List<Display.ItemDisplay> saved = partsOn(mob);
        parts.forEach(part -> {
            if (!saved.contains(part)) part.discard();
        });
        parts.clear();
        shown.clear();
        if (saved.size() == rig.parts().size()) {
            parts.addAll(saved);
            return;
        }
        saved.forEach(Entity::discard);
        ServerLevel level = (ServerLevel) mob.level();
        for (Rig.Part piece : rig.parts()) {
            Display.ItemDisplay part = Compat.newItemDisplay(level);
            part.setPos(mob.getX(), mob.getY(), mob.getZ());
            part.getSlot(0).set(Compat.partItem(piece.model(), piece.customModelData()));
            part.setAttached(HornetMod.PART, piece.name());
            if (piece.kind() == Rig.Kind.CLOAK) {
                ((DisplayAccessor) part).hornet$setShadowRadius(0.4f);
                ((DisplayAccessor) part).hornet$setShadowStrength(0.8f);
            }
            // Mounted before it enters the world, so it is never seen there without her.
            Compat.ride(part, mob);
            level.addFreshEntity(part);
            parts.add(part);
        }
    }
}
