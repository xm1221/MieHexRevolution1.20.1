package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmBlueprintIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import net.minecraft.core.BlockPos
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID

internal object RealmActionSupport {

    fun List<Iota>.getRealm(idx: Int, argc: Int = 0): RealmIota {
        val x = this.getOrElse(idx) { throw MishapNotEnoughArgs(idx + 1, this.size) }
        if (x is RealmIota) return x
        throw MishapInvalidIota.ofType(x, if (argc == 0) idx else argc - (idx + 1), "realm_iota")
    }

    fun List<Iota>.getNoiseMap(idx: Int, argc: Int = 0): NoiseMapIota {
        val x = this.getOrElse(idx) { throw MishapNotEnoughArgs(idx + 1, this.size) }
        if (x is NoiseMapIota) return x
        throw MishapInvalidIota.ofType(x, if (argc == 0) idx else argc - (idx + 1), "noise_map_iota")
    }

    fun List<Iota>.getRealmBlueprint(idx: Int, argc: Int = 0): RealmBlueprintIota {
        val x = this.getOrElse(idx) { throw MishapNotEnoughArgs(idx + 1, this.size) }
        if (x is RealmBlueprintIota) return x
        throw MishapInvalidIota.ofType(x, if (argc == 0) idx else argc - (idx + 1), "realm_blueprint_iota")
    }

    fun checkOwnerOrOp(env: CastingEnvironment, ownerUuid: UUID) {
        val caster = env.castingEntity
        if (caster is ServerPlayer && caster.hasPermissions(2)) return
        val casterUuid = caster?.uuid
        if (casterUuid == null || casterUuid != ownerUuid) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_OWNER)
        }
    }

    fun checkQuota(server: MinecraftServer, ownerUuid: UUID, ephemeral: Boolean) {
        val cfg = Miehex_revolutionServerConfig.config
        val saved = IdeaRealmSavedData.get(server)
        val count = saved.countByOwner(ownerUuid, ephemeral)
        val limit = if (ephemeral) cfg.maxEphemeralRealmsPerPlayer else cfg.maxPersistentRealmsPerPlayer
        if (count >= limit.coerceAtLeast(1)) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.LIMIT_EXCEEDED,
                "$count/$limit",
            )
        }
    }

    fun findOrPrepareLanding(level: ServerLevel, padState: BlockState): BlockPos {
        val candidates = listOf(0 to 0, 8 to 0, -8 to 0, 0 to 8, 0 to -8)
        for ((x, z) in candidates) {
            surfaceAt(level, x, z)?.let { return it }
        }
        val baseY = 63
        for (dx in -1..1) {
            for (dz in -1..1) {
                val floorPos = BlockPos(dx, baseY, dz)
                if (level.getBlockState(floorPos).isAir) {
                    level.setBlockAndUpdate(floorPos, padState)
                }
            }
        }
        return BlockPos(0, baseY + 1, 0)
    }

    private fun surfaceAt(level: ServerLevel, x: Int, z: Int): BlockPos? {
        runCatching { level.getChunk(x shr 4, z shr 4) }.onFailure { return null }
        var y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z)
        if (y < level.minBuildHeight + 1) y = level.minBuildHeight + 1
        val limit = level.maxBuildHeight - 2
        while (y <= limit) {
            val pos = BlockPos(x, y, z)
            val below = level.getBlockState(pos.below())
            val feet = level.getBlockState(pos)
            val head = level.getBlockState(pos.above())
            if (!below.isAir && feet.isAir && head.isAir) {
                return pos
            }
            y++
        }
        return null
    }
}
