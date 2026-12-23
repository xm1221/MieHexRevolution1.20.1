package cn.xm1221.MieHexRevolution.ideawork.noise

import cn.xm1221.MieHexRevolution.Miehex_revolution
import com.mojang.serialization.Lifecycle
import net.minecraft.core.MappedRegistry
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.dimension.LevelStem
import net.minecraft.world.level.levelgen.WorldDimensions

/**
 * Filters runtime IdeaWork / [FiniteRealmChunkGenerator] [LevelStem] entries out of
 * [WorldDimensions] before `WorldGenSettings` is encoded into `level.dat`.
 *
 * Runtime realms use transient chunk generators/density functions and dynamic `ideawork:*`
 * biomes that are restored on server start via IdeaWork manifests (`dimensions.json`) and
 * [IdeaStemBuilder.resolveForRestart]; writing them into `level.dat` causes `WorldGenSettings`
 * encoding to fail (omitting the whole `WorldGenSettings` compound from `level.dat`) and breaks
 * subsequent world loads.
 */
object WorldGenSettingsFilter {
    const val IDEAWORK_NAMESPACE = "ideawork"

    fun shouldExcludeKey(location: ResourceLocation): Boolean =
        location.namespace == IDEAWORK_NAMESPACE

    fun shouldExclude(key: ResourceKey<LevelStem>, stem: LevelStem): Boolean =
        shouldExcludeKey(key.location()) || stem.generator() is FiniteRealmChunkGenerator

    @JvmStatic
    fun filter(dimensions: WorldDimensions): WorldDimensions {
        val src = dimensions.dimensions()
        val entries = src.entrySet()
        if (entries.none { (key, stem) -> shouldExclude(key, stem) }) {
            return dimensions
        }

        val filtered = MappedRegistry(Registries.LEVEL_STEM, src.registryLifecycle())
        for ((key, stem) in entries) {
            if (!shouldExclude(key, stem)) {
                filtered.register(key, stem, src.lifecycle(stem) ?: Lifecycle.stable())
            }
        }
        filtered.freeze()

        if (filtered.get(LevelStem.OVERWORLD) == null) {
            Miehex_revolution.LOGGER.warn(
                "WorldGenSettingsFilter: filtered LEVEL_STEM registry is missing minecraft:overworld; falling back to unfiltered WorldDimensions.",
            )
            return dimensions
        }
        return WorldDimensions(filtered)
    }
}
