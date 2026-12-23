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
import kotlin.math.abs
import kotlin.math.max

/**
 * Simplified proportional billing & incubation model for World Keystone creation and ring expansion.
 */
object RealmKeystoneCost {
    const val VOID_STONE_PER_CHUNK = 8
    const val VOID_AMETHYST_PER_CHUNK = 1
    const val VOID_MEDIA_DUST_PER_CHUNK = 40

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
            addMaterial(STONE_ID, delta * VOID_STONE_PER_CHUNK)
            addMaterial(AMETHYST_BLOCK_ID, delta * VOID_AMETHYST_PER_CHUNK)
            val voidMedia = (delta * VOID_MEDIA_DUST_PER_CHUNK.toLong()) * MediaConstants.DUST_UNIT
            return KeystoneRequirement(delta, materials, voidMedia, incubation)
        }

        val biomes = blueprint.biomes
        if (biomes.isEmpty()) {
            addMaterial(GRASS_BLOCK_ID, delta * topPer)
            addMaterial(DIRT_ID, delta * underPer)
        } else if (biomes.size == 1) {
            val spirit = biomes[0].spirit
            addMaterial(spirit.effectiveTopBlockId(), delta * topPer)
            addMaterial(spirit.effectiveUnderBlockId(), delta * underPer)
        } else {
            val hits = IntArray(biomes.size)
            val startRing = (builtRadius + 1).coerceAtLeast(0)
            val endRing = targetRadius.coerceAtLeast(0)
            for (r in startRing..endRing) {
                for (cx in -r..r) {
                    for (cz in -r..r) {
                        if (max(abs(cx), abs(cz)) != r) continue
                        val baseX = (cx shl 4).toDouble()
                        val baseZ = (cz shl 4).toDouble()
                        // 2x2 sub-chunk sampling matches climate noise channels used in terrain generation.
                        for (ox in SAMPLE_OFFSETS) {
                            for (oz in SAMPLE_OFFSETS) {
                                val idx = blueprint.sampleBiomeIndexAt(baseX + ox, baseZ + oz)
                                if (idx in hits.indices) {
                                    hits[idx]++
                                }
                            }
                        }
                    }
                }
            }
            val totalSamples = hits.sum()
            val topAlloc = distributeProportional(hits, totalSamples, delta * topPer)
            val underAlloc = distributeProportional(hits, totalSamples, delta * underPer)
            biomes.forEachIndexed { idx, entry ->
                if (hits[idx] <= 0) return@forEachIndexed
                val spirit = entry.spirit
                val isCustomTop = spirit.mode == BiomeSpiritMode.CUSTOM && spirit.topBlockId != null
                val isCustomUnder = spirit.mode == BiomeSpiritMode.CUSTOM && spirit.underBlockId != null
                // Ensure every actually-generated custom surface/subsurface block pays at least 1 chunk share (anti-smuggling).
                val topAmt = if (isCustomTop) max(topAlloc[idx], topPer) else topAlloc[idx]
                val underAmt = if (isCustomUnder) max(underAlloc[idx], underPer) else underAlloc[idx]
                if (topAmt > 0) {
                    addMaterial(spirit.effectiveTopBlockId(), topAmt)
                }
                if (underAmt > 0) {
                    addMaterial(spirit.effectiveUnderBlockId(), underAmt)
                }
            }
        }

        addMaterial(STONE_ID, delta * stonePer)
        val media = delta.toLong() * dustPer.toLong() * MediaConstants.DUST_UNIT
        return KeystoneRequirement(delta, materials, media, incubation)
    }

    private val SAMPLE_OFFSETS = doubleArrayOf(4.0, 12.0)

    private fun distributeProportional(hits: IntArray, totalSamples: Int, totalBudget: Int): IntArray {
        val result = IntArray(hits.size)
        if (totalSamples <= 0 || totalBudget <= 0) return result
        val remainders = LongArray(hits.size)
        var allocated = 0
        for (i in hits.indices) {
            if (hits[i] <= 0) continue
            val numerator = hits[i].toLong() * totalBudget.toLong()
            val floorVal = (numerator / totalSamples.toLong()).toInt()
            result[i] = floorVal
            remainders[i] = numerator % totalSamples.toLong()
            allocated += floorVal
        }
        var leftover = totalBudget - allocated
        if (leftover > 0) {
            val order = hits.indices
                .filter { hits[it] > 0 }
                .sortedWith(compareByDescending<Int> { remainders[it] }.thenBy { it })
            var cursor = 0
            while (leftover > 0 && order.isNotEmpty()) {
                result[order[cursor % order.size]]++
                cursor++
                leftover--
            }
        }
        return result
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
