package dev.hornet.client.mixin;

import dev.hornet.client.FollowCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Puts the picture's camera where {@link FollowCamera} wants it. Part of the fortress run, never shipped. */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Shadow
    protected abstract void setRotation(float yRot, float xRot);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void hornet$follow(float partialTicks, CallbackInfo info) {
        if (!FollowCamera.active()) return;
        Vec3 at = FollowCamera.position(partialTicks);
        Vec3 d = FollowCamera.focus(partialTicks).subtract(at);
        setRotation((float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) Math.toDegrees(-Math.atan2(d.y, d.horizontalDistance())));
        setPosition(at);
    }
}
