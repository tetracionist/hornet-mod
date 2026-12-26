package dev.hornet.camera;

import dev.hornet.client.FortressCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Films from where {@link FortressCamera} wants to stand instead of from behind the player. */
@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow
    protected abstract void setRotation(float yaw, float pitch);

    @Shadow
    protected abstract void setPosition(Vec3 position);

    @Inject(method = "alignWithEntity", at = @At("TAIL"))
    private void hornet$film(float partialTick, CallbackInfo info) {
        if (FortressCamera.at == null) return;
        setRotation(FortressCamera.yaw, FortressCamera.pitch);
        setPosition(FortressCamera.at);
    }
}
