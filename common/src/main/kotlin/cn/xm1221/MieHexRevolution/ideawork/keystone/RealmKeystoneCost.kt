package cn.xm1221.MieHexRevolution.ideawork.keystone

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.item.Item
import net.minecraft.world.item.Items

/**
 * Simplified proportional billing & incubation model for World Keystone creation and ring expansion.
 */
object RealmKeystoneCost {
    val STONE_ID = ResourceLocation("minecraft", "stone")
    val AMETHYST_BLOCK_ID = ResourceLocation("minecraft", "amethyst_block")
    val GRASS_BLOCK_ID = ResourceLocation("minecraft", "grass_block")
    val DIRT_ID = ResourceLocation("minecraft", "dirt")
    val MYCELIUM_ID = ResourceLocation("minecraft", "mycelium")
    val PODZOL_ID = ResourceLocation("minecraft", "podzol")
    val COBBLESTONE_ID = ResourceLocation("minecraft", "cobblestone")
    val DEEPSLATE_ID = ResourceLocation("minecraft", "deepslate")
    val COBBLED_DEEPSLATE_ID = ResourceLocation("minecraft", "cobbled_deepslate")
    val SNOW_BLOCK_ID = ResourceLocation("minecraft", "snow_block")
    val SNOW_ID = ResourceLocation("minecraft", "snow")

    data class KeystoneRequirement(
        val deltaChunks: Int,
        val materials: Map<ResourceLocation, Int>,
        val mediaCost: Long,
        val incubationTicks: Int,
    ) {
        val isEmpty: Boolean get() = deltaChunks <= 0
    }

    fun compute(
        blueprint: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
        cfg: Miehex_revolutionServerConfig.ServerConfig = Miehex_revolutionServerConfig.config,
    ): KeystoneRequirement = compute(
        blueprint = blueprint,
        builtRadius = builtRadius,
        targetRadius = targetRadius,
        topBlocksPerChunk = cfg.keystoneTopBlocksPerChunk,
        underBlocksPerChunk = cfg.keystoneUnderBlocksPerChunk,
        baseStonePerChunk = cfg.keystoneBaseStonePerChunk,
        mediaDustPerChunk = cfg.keystoneMediaDustPerChunk,
        baseIncubationTicks = cfg.keystoneBaseIncubationTicks,
        incubationTicksPerChunk = cfg.keystoneIncubationTicksPerChunk,
    )

    fun compute(
        blueprint: RealmBlueprint,
        builtRadius: Int,
        targetRadius: Int,
        topBlocksPerChunk: Int,
        underBlocksPerChunk: Int,
        baseStonePerChunk: Int,
        mediaDustPerChunk: Int,
        baseIncubationTicks: Int,
        incubationTicksPerChunk: Int,
    ): KeystoneRequirement {
        val delta = FiniteChunkMath.deltaChunks(builtRadius, targetRadius)
        if (delta <= 0) {
            return KeystoneRequirement(0, emptyMap(), 0L, 0)
        }

        val topPer = topBlocksPerChunk.coerceAtLeast(1)
        val underPer = underBlocksPerChunk.coerceAtLeast(1)
        val stonePer = baseStonePerChunk.coerceAtLeast(1)
        val dustPer = mediaDustPerChunk.coerceAtLeast(1)
        val incubation = (baseIncubationTicks + delta * incubationTicksPerChunk).coerceIn(60, 1200)

        val materials = LinkedHashMap<ResourceLocation, Int>()
        fun addMaterial(id: ResourceLocation, amount: Int) {
            if (amount <= 0) return
            materials[id] = (materials[id] ?: 0) + amount
        }

        if (blueprint.isVoid) {
            addMaterial(STONE_ID, delta * 32)
            addMaterial(AMETHYST_BLOCK_ID, delta * 4)
            val voidMedia = (delta * 60L) * MediaConstants.DUST_UNIT
            return KeystoneRequirement(delta, materials, voidMedia, incubation)
        }

        val biomes = blueprint.biomes
        if (biomes.isEmpty()) {
            addMaterial(GRASS_BLOCK_ID, delta * topPer)
            addMaterial(DIRT_ID, delta * underPer)
        } else {
            val count = biomes.size
            val baseShare = delta / count
            val remainder = delta % count
            biomes.forEachIndexed { idx, entry ->
                val spirit = entry.spirit
                val share = baseShare + if (idx < remainder) 1 else 0
                val isCustomTop = spirit.mode == BiomeSpiritMode.CUSTOM && spirit.topBlockId != null
                val isCustomUnder = spirit.mode == BiomeSpiritMode.CUSTOM && spirit.underBlockId != null
                // Ensure every custom surface/subsurface block pays at least 1 share (anti-smuggling).
                val topShare = if (isCustomTop) share.coerceAtLeast(1) else share
                val underShare = if (isCustomUnder) share.coerceAtLeast(1) else share
                if (topShare > 0) {
                    addMaterial(spirit.effectiveTopBlockId(), topShare * topPer)
                }
                if (underShare > 0) {
                    addMaterial(spirit.effectiveUnderBlockId(), underShare * underPer)
                }
            }
        }

        addMaterial(STONE_ID, delta * stonePer)
        val media = delta.toLong() * dustPer.toLong() * MediaConstants.DUST_UNIT
        return KeystoneRequirement(delta, materials, media, incubation)
    }

    /**
     * Checks whether [offeredItemId] satisfies [requiredBlockId].
     * Survival-friendly base blocks accept common substitutes; custom/valuable blocks require exact match.
     */
    fun matchesRequirement(requiredBlockId: ResourceLocation, offeredItemId: ResourceLocation): Boolean {
        if (requiredBlockId == offeredItemId) return true
        return when (requiredBlockId) {
            GRASS_BLOCK_ID, MYCELIUM_ID, PODZOL_ID -> offeredItemId == DIRT_ID
            STONE_ID -> offeredItemId == COBBLESTONE_ID || offeredItemId == DEEPSLATE_ID || offeredItemId == COBBLED_DEEPSLATE_ID
            DEEPSLATE_ID -> offeredItemId == COBBLED_DEEPSLATE_ID
            SNOW_BLOCK_ID -> offeredItemId == SNOW_ID
            else -> false
        }
    }

    fun mediaValueOfItem(item: Item): Long = when (item) {
        HexItems.AMETHYST_DUST -> MediaConstants.DUST_UNIT
        Items.AMETHYST_SHARD -> MediaConstants.SHARD_UNIT
        HexItems.CHARGED_AMETHYST -> MediaConstants.CRYSTAL_UNIT
        else -> 0L
    }
}
