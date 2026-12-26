package dev.hornet.mixin;

import com.mojang.math.Transformation;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The game only lets commands pose a display entity; these open the same setters to the mod. */
@Mixin(Display.class)
public interface DisplayAccessor {
    @Invoker("setTransformation")
    void hornet$setTransformation(Transformation transformation);

    @Invoker("setTransformationInterpolationDuration")
    void hornet$setInterpolationDuration(int ticks);

    @Invoker("setShadowRadius")
    void hornet$setShadowRadius(float radius);

    @Invoker("setShadowStrength")
    void hornet$setShadowStrength(float strength);

    /** Clients restart a glide between two poses only when this value arrives again, even if it is unchanged. */
    @Accessor("DATA_TRANSFORMATION_INTERPOLATION_START_DELTA_TICKS_ID")
    static EntityDataAccessor<Integer> hornet$interpolationStart() {
        throw new AssertionError();
    }
}
