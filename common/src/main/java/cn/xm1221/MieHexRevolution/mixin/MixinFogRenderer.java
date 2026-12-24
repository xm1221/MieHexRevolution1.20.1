package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.client.SkyTintHooks;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tints horizon & atmospheric fog alongside {@link MixinClientLevelSkyColor} so custom realm
 * sky pigments visibly color the entire sky dome and horizon (even during rain/snow or dusk).
 */
@Mixin(FogRenderer.class)
public abstract class MixinFogRenderer {

    @Shadow
    private static float fogRed;

    @Shadow
    private static float fogGreen;

    @Shadow
    private static float fogBlue;

    @Inject(method = "setupColor", at = @At("TAIL"))
    private static void miehex_revolution$tintHorizonFog(
            Camera camera,
            float partialTicks,
            ClientLevel level,
            int renderDistanceChunks,
            float bossColorModifier,
            CallbackInfo ci) {
        if (camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        float[] tinted = SkyTintHooks.tintFogColor(level, fogRed, fogGreen, fogBlue, camera.getPosition());
        if (tinted != null) {
            fogRed = tinted[0];
            fogGreen = tinted[1];
            fogBlue = tinted[2];
            RenderSystem.clearColor(fogRed, fogGreen, fogBlue, 0.0F);
        }
    }
}
