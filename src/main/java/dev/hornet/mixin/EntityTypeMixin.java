package dev.hornet.mixin;

import dev.hornet.HornetMod;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * From Minecraft 26.2 the game no longer creates monsters at all while the difficulty is Peaceful, not even
 * when it loads them from a saved chunk. A Hornet whose chunk loaded in Peaceful would silently be gone.
 */
@Mixin(EntityType.class)
abstract class EntityTypeMixin {
    /**
     * Lets her kind of body be created. Real wither skeletons are removed again on their first tick, as in
     * older versions. The method does not exist before 26.2, hence require = 0.
     */
    @Inject(method = "canSpawn", at = @At("HEAD"), cancellable = true, require = 0)
    private void hornet$createInPeaceful(Level level, CallbackInfoReturnable<Boolean> cir) {
        if (HornetMod.isBodyType((EntityType<?>) (Object) this)) cir.setReturnValue(true);
    }
}
