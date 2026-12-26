package dev.hornet.core;

import java.util.ArrayList;
import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Turns what she is doing into a position and rotation for every part of her custom model. Pure
 * arithmetic, so it can be unit-tested and rendered outside the game.
 *
 * <p>Everything is in the body space described on {@link Rig}: she faces +Z, her right is -X. Turning
 * about +X by a positive angle tips the top of a part forward; turning about +Y by a positive angle
 * swings its front towards her left.
 */
public final class Pose {
    /** One part's placement: where its pivot goes, how it is turned about that pivot, and its scale. */
    public record Placed(Rig.Part part, Vector3f translation, Quaternionf rotation, float scale) {
    }

    /**
     * @param bodyYaw       Minecraft yaw of her body, in degrees
     * @param headYaw       how far her head is turned from her body, in degrees, positive to her right
     * @param headPitch     degrees she looks down
     * @param walkPhase     advances with the distance she has walked; one stride is 2 pi
     * @param speed         blocks per tick along the ground
     * @param verticalSpeed blocks per tick, positive upward
     * @param swing         progress of a needle slash from 0 to 1, or a negative number when there is none
     * @param cast          the skill she is using, or null
     * @param dying         0 while alive, rising to 1 as she collapses
     */
    public record Input(float bodyYaw, float headYaw, float headPitch, float walkPhase, float speed,
                        float verticalSpeed, boolean onGround, float swing, Skill cast, int castTick, int age,
                        float dying) {
        public static Input standing(int age) {
            return new Input(0, 0, 0, 0, 0, 0, true, -1, null, 0, age, 0);
        }
    }

    private Pose() {
    }

    /** @param rideHeight how far above her feet the game holds the parts; taken off every translation */
    public static List<Placed> of(Rig rig, Input in, float rideHeight) {
        float t = in.age();
        float move = in.onGround() ? clamp(in.speed() / 0.3f, 0, 1) : 0;
        Skill cast = in.cast();
        int ct = in.castTick();

        // ---- the whole body: crouch, bob, lean, spin
        float crouch = 0;
        float lean = 0.3f * move;
        float spin = 0;
        if (cast == Skill.NEEDLE_STRIKE && ct < 14) crouch = 0.1f;
        if (cast == Skill.SILK_SOAR && ct < 10) crouch = 0.18f;
        if (cast == Skill.BIND) crouch = 0.12f;
        if (cast == Skill.SWIFT_STEP || cast == Skill.SHARPDART) lean = 0.6f;
        if (cast == Skill.THREAD_STORM) spin = ct * 0.9f;
        float bob = (float) Math.sin(in.walkPhase() * 2) * 0.03f * move + (float) Math.sin(t * 0.08f) * 0.012f;
        float drop = in.dying() * 0.7f;
        float size = 1 - in.dying();

        Vector3f hips = new Vector3f(rig.first(Rig.Kind.CLOAK).rest());
        Quaternionf turn = new Quaternionf().rotateY((float) Math.toRadians(-in.bodyYaw()) + spin);
        Quaternionf leanTurn = new Quaternionf().rotateX(lean);

        // ---- the needle arm
        Quaternionf needleTurn = new Quaternionf().rotateX(0.35f);
        Vector3f needleShift = new Vector3f();
        if (in.swing() >= 0) {
            float s = ease(clamp(in.swing(), 0, 1));
            needleTurn = new Quaternionf().rotateY(lerp(-1.4f, 1.4f, s)).rotateX(-0.1f);
            float reach = (float) Math.sin(Math.PI * s);
            needleShift.set(0.3f * reach, 0.1f * reach, 0.25f * reach);
        } else if (cast != null) {
            switch (cast) {
                case NEEDLE_STRIKE -> {
                    if (ct < 14) needleTurn = new Quaternionf().rotateY(-1.5f).rotateX(-0.2f);
                }
                case SILKSPEAR -> {
                    if (ct < 4) {
                        needleTurn = new Quaternionf().rotateY(-0.6f);
                        needleShift.set(0, 0.2f, -0.25f);
                    } else {
                        needleTurn = new Quaternionf();
                        needleShift.set(0.2f, 0.2f, 0.45f);
                    }
                }
                case SHARPDART, CLAWLINE, SWIFT_STEP -> {
                    needleTurn = new Quaternionf();
                    needleShift.set(0.2f, 0.15f, 0.4f);
                }
                case CROSS_STITCH -> {
                    needleTurn = new Quaternionf().rotateX((float) -Math.PI / 2).rotateZ(0.5f);
                    needleShift.set(0.3f, 0, 0.35f);
                }
                case DOWN_STRIKE -> {
                    needleTurn = new Quaternionf().rotateX((float) Math.PI / 2);
                    needleShift.set(0.3f, -0.2f, 0.1f);
                }
                case SILK_SOAR -> {
                    if (ct >= 10) needleTurn = new Quaternionf().rotateX((float) -Math.PI / 2);
                }
                case NEEDOLIN -> {
                    needleTurn = new Quaternionf().rotateY((float) Math.PI / 2).rotateX(-0.15f);
                    needleShift.set(-0.1f, 0.15f, 0.3f);
                }
                default -> {
                }
            }
        }

        List<Placed> placed = new ArrayList<>(rig.parts().size());
        for (Rig.Part part : rig.parts()) {
            Quaternionf local = new Quaternionf().rotateY(part.restYaw());
            Vector3f at = new Vector3f(part.rest());
            boolean leans = true;
            switch (part.kind()) {
                case HEAD -> {
                    float yaw = (float) Math.toRadians(-clamp(in.headYaw(), -75, 75));
                    float pitch = (float) Math.toRadians(clamp(in.headPitch(), -40, 40));
                    if (cast == Skill.BIND) pitch += 0.4f;
                    if (cast == Skill.NEEDOLIN) yaw += (float) Math.sin(ct * 0.2f) * 0.25f;
                    // The head undoes the lean so that she keeps looking where she is going.
                    local.rotateY(yaw).rotateX(pitch - lean * 0.8f + (float) Math.sin(t * 0.05f) * 0.02f);
                }
                case CLOAK -> {
                }
                case FLAP -> local.rotateX(-flapLift(part, in, move, cast, ct, t));
                case LEG_LEFT, LEG_RIGHT -> {
                    leans = false;
                    float side = part.kind() == Rig.Kind.LEG_LEFT ? 1 : -1;
                    float stride = in.onGround() ? side * 0.8f * move * (float) Math.sin(in.walkPhase()) : 0.25f + side * 0.15f;
                    local.rotateX(stride);
                    at.y -= crouch * 0.5f;
                }
                case NEEDLE -> {
                    local.mul(needleTurn);
                    at.add(needleShift);
                }
            }
            if (leans) {
                at.sub(hips).rotate(leanTurn).add(hips);
                at.y += bob - crouch;
                local.premul(leanTurn);
            }
            at.y -= drop;
            at.rotate(turn);
            at.y -= rideHeight;
            placed.add(new Placed(part, at, local.premul(turn).normalize(), size));
        }
        return placed;
    }

    /** How far, in radians, a cloak flap swings out from the way it hangs at rest. */
    private static float flapLift(Rig.Part flap, Input in, float move, Skill cast, int castTick, float t) {
        int seed = flap.name().hashCode() & 7;
        // +1 for the flap at her front, -1 for the one at her back
        float facing = (float) Math.cos(flap.restYaw());
        float lift = 0.04f * (float) Math.sin(t * 0.1f + seed * 1.7f);
        lift += move * (0.75f * Math.max(0, -facing) - 0.1f * Math.max(0, facing));
        lift += 0.1f * move * (float) Math.sin(in.walkPhase() * 2 + seed);
        if (!in.onGround()) {
            lift += in.verticalSpeed() < 0 ? clamp(-in.verticalSpeed() * 2.8f, 0, 1.3f) : -Math.min(0.15f, in.verticalSpeed() * 0.3f);
        }
        if (cast == Skill.THREAD_STORM) lift += 1.1f;
        if (cast == Skill.BIND) lift -= 0.2f;
        if (cast == Skill.SILK_SOAR) lift += castTick < 10 ? 0.5f : -0.2f;
        if (cast == Skill.SWIFT_STEP || cast == Skill.SHARPDART) lift += 0.9f * Math.max(0, -facing);
        return clamp(lift, -0.15f, 1.6f);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static float lerp(float from, float to, float amount) {
        return from + (to - from) * amount;
    }

    private static float ease(float x) {
        return x * x * (3 - 2 * x);
    }
}
