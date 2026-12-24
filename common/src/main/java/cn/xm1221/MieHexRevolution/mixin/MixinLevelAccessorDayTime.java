package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LevelAccessor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Ensures {@link LevelAccessor#dayTime()} (used by {@code LevelTimeAccess.getTimeOfDay} /
 * {@code ServerLevel.updateSkyBrightness}) also observes each Idea Realm's independent day-night clock.
 */
@Mixin(LevelAccessor.class)
public interface MixinLevelAccessorDayTime {

    @Inject(method = "dayTime", at = @At("HEAD"), cancellable = true)
    private void miehex_revolution$customRealmDayTime(CallbackInfoReturnable<Long> cir) {
        if (this instanceof ServerLevel sl) {
            Long custom = IdeaRealmRuntime.INSTANCE.getTrackedServerDayTime(sl.dimension().location());
            if (custom != null) {
                cir.setReturnValue(custom);
            }
        }
    }
}
