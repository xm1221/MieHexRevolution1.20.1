package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.client.ideawork.RealmCinematicDirector;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Applies subtle damped camera micro-tremor during spatial rift fracture / collapse and
 * smooth FOV decompression breath when stepping through a Realm Keystone gate.
 */
@Mixin(GameRenderer.class)
public abstract class MixinGameRenderer {

    @Inject(method = "bobHurt", at = @At("TAIL"))
    private void miehex_revolution$applySpatialTremor(PoseStack poseStack, float partialTicks, CallbackInfo ci) {
        float[] tremor = RealmCinematicDirector.computeCameraTremor();
        if (tremor != null) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(tremor[0]));
            poseStack.mulPose(Axis.XP.rotationDegrees(tremor[1]));
        }
    }

    @Inject(method = "getFov", at = @At("RETURN"), cancellable = true)
    private void miehex_revolution$applyTeleportFovBreath(
            Camera camera,
            float partialTicks,
            boolean useFOVSetting,
            CallbackInfoReturnable<Double> cir) {
        double mult = RealmCinematicDirector.computeFovMultiplier();
        if (mult != 1.0) {
            cir.setReturnValue(cir.getReturnValue() * mult);
        }
    }
}
