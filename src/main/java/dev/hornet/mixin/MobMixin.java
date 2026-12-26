package dev.hornet.mixin;

import dev.hornet.HornetMod;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hornet's body is a monster's, so two of the game's monster rules have to make an exception for her. */
@Mixin(Mob.class)
abstract class MobMixin {
    /** Monsters are deleted in Peaceful and when no player is near. */
    @Inject(method = "checkDespawn", at = @At("HEAD"), cancellable = true)
    private void hornet$keep(CallbackInfo ci) {
        if (HornetMod.isKept((Mob) (Object) this)) ci.cancel();
    }

    /** Golems and wolves attack monsters on sight, and a skeleton's own instincts pick fights with players. */
    @Inject(method = "setTarget", at = @At("HEAD"), cancellable = true)
    private void hornet$chooseTargets(LivingEntity target, CallbackInfo ci) {
        if (target != null && !HornetMod.mayTarget((Mob) (Object) this, target)) ci.cancel();
    }
}
