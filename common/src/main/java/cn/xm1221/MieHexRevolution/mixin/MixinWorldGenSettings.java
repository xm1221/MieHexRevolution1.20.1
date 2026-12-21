package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.ideawork.noise.WorldGenSettingsFilter;
import net.minecraft.world.level.levelgen.WorldDimensions;
import net.minecraft.world.level.levelgen.WorldGenSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Strips runtime IdeaWork / FiniteRealmChunkGenerator dimensions before vanilla encodes
 * WorldGenSettings into level.dat; IdeaWork restores persistent realms via SERVER_STARTED.
 */
@Mixin(WorldGenSettings.class)
public final class MixinWorldGenSettings {

    @ModifyVariable(
        method = "encode(Lcom/mojang/serialization/DynamicOps;Lnet/minecraft/world/level/levelgen/WorldOptions;Lnet/minecraft/world/level/levelgen/WorldDimensions;)Lcom/mojang/serialization/DataResult;",
        at = @At("HEAD"),
        argsOnly = true
    )
    private static WorldDimensions miehex_revolution$excludeRuntimeRealms(WorldDimensions dimensions) {
        return WorldGenSettingsFilter.filter(dimensions);
    }
}
