package cn.xm1221.MieHexRevolution.client.ideawork

import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import net.minecraft.client.Minecraft
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.ItemStack

/**
 * Client-only color resolver for [BiomeSpiritItem] layered tinting and tooltip previews.
 */
object BiomeSpiritClientVisuals {

    fun resolveColors(spec: BiomeSpiritSpec): BiomeSpiritSpec.DisplayColors =
        spec.resolveDisplayColors(::lookupClientBiomeColors)

    fun getItemColor(stack: ItemStack, tintIndex: Int): Int {
        val colors = resolveColors(BiomeSpiritItem.readSpec(stack))
        return when (tintIndex) {
            0 -> colors.skyRgb
            1 -> colors.waterRgb
            2 -> colors.grassRgb
            3 -> colors.surfaceRgb
            else -> 0xFFFFFF
        }
    }

    private fun lookupClientBiomeColors(biomeId: ResourceLocation): BiomeSpiritSpec.DisplayColors? {
        val level = Minecraft.getInstance().level ?: return null
        val registry = runCatching { level.registryAccess().registryOrThrow(Registries.BIOME) }.getOrNull()
            ?: return null
        val biome = registry.getOptional(ResourceKey.create(Registries.BIOME, biomeId)).orElse(null)
            ?: return null
        val effects = biome.specialEffects
        val grass = runCatching { biome.getGrassColor(0.0, 0.0) }.getOrElse { BiomeSpiritSpec.DEFAULT_GRASS_COLOR }
        val foliage = runCatching { biome.foliageColor }.getOrElse { BiomeSpiritSpec.DEFAULT_FOLIAGE_COLOR }
        return BiomeSpiritSpec.DisplayColors(
            skyRgb = effects.skyColor and 0xFFFFFF,
            fogRgb = effects.fogColor and 0xFFFFFF,
            waterRgb = effects.waterColor and 0xFFFFFF,
            grassRgb = grass and 0xFFFFFF,
            foliageRgb = foliage and 0xFFFFFF,
            surfaceRgb = grass and 0xFFFFFF,
        )
    }
}
