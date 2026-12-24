package cn.xm1221.MieHexRevolution.ideawork

import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.world.level.saveddata.SavedData
import java.util.UUID

/**
 * Overworld-anchored [SavedData] storing MieHexRevolution realm metadata so persistent
 * [cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint] stems, pigment sky tint colors,
 * and ephemeral auto-expiry survive server restarts and ticks.
 */
class IdeaRealmSavedData : SavedData() {
    data class RealmMeta(
        val dimId: ResourceLocation,
        val ownerUuid: UUID,
        val presetIndex: Int,
        val ephemeral: Boolean,
        val infinite: Boolean,
        val primaryRgb: Int,
        val secondaryRgb: Int,
        val skyTintStrength: Double,
        val seedItemId: ResourceLocation?,
        val dimensionTypeId: ResourceLocation,
        val blueprintTag: CompoundTag?,
        val worldSeed: Long,
        val ephemeralExpireServerTick: Long,
        val chunkRadius: Int = 0,
        val initialGenesisCompleted: Boolean = true,
        val skyColors: List<Int> = emptyList(),
        val dayCycleTicks: Long = cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS,
        val currentDayTime: Long = 6000L,
        val returnGatePos: net.minecraft.core.BlockPos? = null,
    ) {
        fun toTag(): CompoundTag = CompoundTag().apply {
            putString(KEY_DIM, dimId.toString())
            putUUID(KEY_OWNER, ownerUuid)
            putInt(KEY_PRESET, presetIndex)
            putBoolean(KEY_EPHEMERAL, ephemeral)
            putBoolean(KEY_INFINITE, infinite)
            putInt(KEY_PRIMARY_RGB, primaryRgb)
            putInt(KEY_SECONDARY_RGB, secondaryRgb)
            putDouble(KEY_TINT_STRENGTH, skyTintStrength)
            if (seedItemId != null) putString(KEY_SEED_ITEM, seedItemId.toString())
            putString(KEY_DIM_TYPE, dimensionTypeId.toString())
            if (blueprintTag != null) put(KEY_BLUEPRINT, blueprintTag.copy())
            putLong(KEY_WORLD_SEED, worldSeed)
            putLong(KEY_EXPIRE_TICK, ephemeralExpireServerTick)
            putInt(KEY_CHUNK_RADIUS, chunkRadius.coerceAtLeast(0))
            putBoolean(KEY_GENESIS_DONE, initialGenesisCompleted)
            if (skyColors.isNotEmpty()) {
                putIntArray(KEY_SKY_COLORS, skyColors.map { it and 0xFFFFFF }.toIntArray())
            }
            putLong(KEY_DAY_CYCLE, dayCycleTicks)
            putLong(KEY_DAY_TIME, currentDayTime)
            returnGatePos?.let { putLong(KEY_RETURN_GATE_POS, it.asLong()) }
        }

        companion object {
            private const val KEY_DIM = "dim"
            private const val KEY_OWNER = "owner"
            private const val KEY_PRESET = "preset"
            private const val KEY_EPHEMERAL = "ephemeral"
            private const val KEY_INFINITE = "infinite"
            private const val KEY_PRIMARY_RGB = "primaryRgb"
            private const val KEY_SECONDARY_RGB = "secondaryRgb"
            private const val KEY_TINT_STRENGTH = "tintStrength"
            private const val KEY_SEED_ITEM = "seedItem"
            private const val KEY_DIM_TYPE = "dimType"
            private const val KEY_BLUEPRINT = "blueprint"
            private const val KEY_WORLD_SEED = "seed"
            private const val KEY_EXPIRE_TICK = "expireTick"
            private const val KEY_CHUNK_RADIUS = "chunkRadius"
            private const val KEY_GENESIS_DONE = "genesisDone"
            private const val KEY_SKY_COLORS = "skyColors"
            private const val KEY_DAY_CYCLE = "dayCycle"
            private const val KEY_DAY_TIME = "dayTime"
            private const val KEY_RETURN_GATE_POS = "returnGatePos"

            fun fromTag(tag: CompoundTag): RealmMeta? {
                val dimId = ResourceLocation.tryParse(tag.getString(KEY_DIM)) ?: return null
                if (!tag.hasUUID(KEY_OWNER)) return null
                val ownerUuid = tag.getUUID(KEY_OWNER)
                val dimType = ResourceLocation.tryParse(tag.getString(KEY_DIM_TYPE))
                    ?: RealmPalette.DIM_TYPE_TWILIGHT
                val seedItem = if (tag.contains(KEY_SEED_ITEM)) {
                    ResourceLocation.tryParse(tag.getString(KEY_SEED_ITEM))
                } else {
                    null
                }
                val bpTag = if (tag.contains(KEY_BLUEPRINT, Tag.TAG_COMPOUND.toInt())) {
                    tag.getCompound(KEY_BLUEPRINT).copy()
                } else {
                    null
                }
                val skyCols = if (tag.contains(KEY_SKY_COLORS, Tag.TAG_INT_ARRAY.toInt())) {
                    tag.getIntArray(KEY_SKY_COLORS).map { it and 0xFFFFFF }
                } else {
                    emptyList()
                }
                val cycleTicks = if (tag.contains(KEY_DAY_CYCLE)) {
                    tag.getLong(KEY_DAY_CYCLE)
                } else {
                    cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
                }
                val dayTime = if (tag.contains(KEY_DAY_TIME)) tag.getLong(KEY_DAY_TIME) else 6000L
                val returnGatePos = if (tag.contains(KEY_RETURN_GATE_POS)) {
                    net.minecraft.core.BlockPos.of(tag.getLong(KEY_RETURN_GATE_POS))
                } else {
                    null
                }
                return RealmMeta(
                    dimId = dimId,
                    ownerUuid = ownerUuid,
                    presetIndex = tag.getInt(KEY_PRESET),
                    ephemeral = tag.getBoolean(KEY_EPHEMERAL),
                    infinite = tag.getBoolean(KEY_INFINITE),
                    primaryRgb = tag.getInt(KEY_PRIMARY_RGB),
                    secondaryRgb = tag.getInt(KEY_SECONDARY_RGB),
                    skyTintStrength = if (tag.contains(KEY_TINT_STRENGTH)) tag.getDouble(KEY_TINT_STRENGTH) else 0.72,
                    seedItemId = seedItem,
                    dimensionTypeId = dimType,
                    blueprintTag = bpTag,
                    worldSeed = tag.getLong(KEY_WORLD_SEED),
                    ephemeralExpireServerTick = tag.getLong(KEY_EXPIRE_TICK),
                    chunkRadius = if (tag.contains(KEY_CHUNK_RADIUS)) tag.getInt(KEY_CHUNK_RADIUS).coerceAtLeast(0) else 0,
                    initialGenesisCompleted = if (tag.contains(KEY_GENESIS_DONE)) tag.getBoolean(KEY_GENESIS_DONE) else true,
                    skyColors = skyCols,
                    dayCycleTicks = cycleTicks,
                    currentDayTime = dayTime,
                    returnGatePos = returnGatePos,
                )
            }
        }
    }

    private val realms = LinkedHashMap<ResourceLocation, RealmMeta>()
    private var nextSequence: Long = 1L

    fun put(meta: RealmMeta) {
        realms[meta.dimId] = meta
        setDirty()
    }

    fun remove(dimId: ResourceLocation): RealmMeta? {
        val removed = realms.remove(dimId)
        if (removed != null) setDirty()
        return removed
    }

    fun get(dimId: ResourceLocation): RealmMeta? = realms[dimId]

    fun all(): List<RealmMeta> = realms.values.toList()

    fun countByOwner(ownerUuid: UUID, ephemeral: Boolean): Int =
        realms.values.count { it.ownerUuid == ownerUuid && it.ephemeral == ephemeral }

    fun allocateSequence(): Long {
        val id = nextSequence++
        setDirty()
        return id
    }

    override fun save(tag: CompoundTag): CompoundTag {
        tag.putLong(KEY_SEQ, nextSequence)
        val list = ListTag()
        for (meta in realms.values) {
            list.add(meta.toTag())
        }
        tag.put(KEY_REALMS, list)
        return tag
    }

    companion object {
        private const val DATA_NAME = "miehex_revolution_idea_realms"
        private const val KEY_SEQ = "nextSeq"
        private const val KEY_REALMS = "realms"

        fun get(server: MinecraftServer): IdeaRealmSavedData =
            server.overworld().dataStorage.computeIfAbsent(
                ::load,
                ::IdeaRealmSavedData,
                DATA_NAME,
            )

        private fun load(tag: CompoundTag): IdeaRealmSavedData {
            val data = IdeaRealmSavedData()
            data.nextSequence = tag.getLong(KEY_SEQ).coerceAtLeast(1L)
            val list = tag.getList(KEY_REALMS, Tag.TAG_COMPOUND.toInt())
            for (i in 0 until list.size) {
                val meta = RealmMeta.fromTag(list.getCompound(i)) ?: continue
                data.realms[meta.dimId] = meta
            }
            return data
        }
    }
}
