package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Supplies per-dimension custom dayTime for cycling Idea Realms on the server so daylight detectors,
 * mob sunburn, and sky brightness follow the realm's configured day-night cycle independently of the Overworld.
 */
@Mixin(Level.class)
public abstract class MixinLevelDayTime {

    @Inject(method = "getDayTime", at = @At("HEAD"), cancellable = true)
    private void miehex_revolution$customRealmDayTime(CallbackInfoReturnable<Long> cir) {
        Level self = (Level) (Object) this;
        if (self instanceof ServerLevel sl) {
            Long custom = IdeaRealmRuntime.INSTANCE.getTrackedServerDayTime(sl.dimension().location());
            if (custom != null) {
                cir.setReturnValue(custom);
            }
        }
    }
}
