package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.ideawork.IdeaWork
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.levelgen.Heightmap
import java.util.UUID
import kotlin.math.abs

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
        // Prune orphaned metadata whose dimension was already destroyed so dead realms never block quota
        if (IdeaWork.isInitialized()) {
            val dimService = IdeaWork.dimensionService()
            for (meta in saved.all()) {
                if (dimService.find(meta.dimId) == null) {
                    saved.remove(meta.dimId)
                    IdeaRealmRuntime.clearRealmClock(meta.dimId)
                }
            }
        }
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
        val candidates = listOf(8 to 8, 0 to 0, 8 to 0, -8 to 0, 0 to 8, 0 to -8)
        for ((x, z) in candidates) {
            surfaceAt(level, x, z)?.let { return it }
        }
        val baseY = 63
        for (dx in -1..1) {
            for (dz in -1..1) {
                val floorPos = BlockPos(8 + dx, baseY, 8 + dz)
                if (level.getBlockState(floorPos).isAir) {
                    level.setBlockAndUpdate(floorPos, padState)
                }
            }
        }
        return BlockPos(8, baseY + 1, 8)
    }

    fun findSafeStandingNear(level: ServerLevel, origin: BlockPos): BlockPos {
        val offsets = listOf(
            0 to 2, 2 to 0, -2 to 0, 0 to -2,
            1 to 1, -1 to 1, 1 to -1, -1 to -1,
            0 to 1, 1 to 0, -1 to 0, 0 to -1,
        )
        val yDeltas = listOf(0, 1, -1, 2)
        for ((dx, dz) in offsets) {
            for (dy in yDeltas) {
                val pos = origin.offset(dx, dy, dz)
                val below = pos.below()
                val above = pos.above()
                if (!level.isInWorldBounds(pos) || !level.isInWorldBounds(above) || !level.isInWorldBounds(below)) continue
                val belowState = level.getBlockState(below)
                val feetState = level.getBlockState(pos)
                val headState = level.getBlockState(above)
                val solidFloor = !belowState.getCollisionShape(level, below).isEmpty && belowState.fluidState.isEmpty
                val clearFeet = feetState.getCollisionShape(level, pos).isEmpty && feetState.fluidState.isEmpty
                val clearHead = headState.getCollisionShape(level, above).isEmpty && headState.fluidState.isEmpty
                if (solidFloor && clearFeet && clearHead) {
                    return pos
                }
            }
        }
        return surfaceAt(level, origin.x + 2, origin.z)
            ?: surfaceAt(level, origin.x, origin.z + 2)
            ?: origin.above()
    }

    fun placeReturnGateNearLanding(
        targetLevel: ServerLevel,
        landing: BlockPos,
        padState: BlockState,
        sourceDimId: ResourceLocation,
        sourcePos: BlockPos,
        realmDimId: ResourceLocation,
        blueprint: RealmBlueprint,
        ownerUuid: UUID?,
        builtRadius: Int,
    ): BlockPos? {
        for (dx in -4..4) {
            for (dy in -4..4) {
                for (dz in -4..4) {
                    val scan = landing.offset(dx, dy, dz)
                    val existing = targetLevel.getBlockEntity(scan) as? RealmKeystoneBlockEntity
                    if (existing != null && existing.isReturnGate) {
                        return scan
                    }
                }
            }
        }

        val candidates = listOf(0 to -2, 2 to 0, -2 to 0, 0 to 2)
        var chosenDx = 0
        var chosenDz = -2
        var gatePos: BlockPos? = null
        for ((dx, dz) in candidates) {
            val surf = surfaceAt(targetLevel, landing.x + dx, landing.z + dz) ?: continue
            if (abs(surf.y - landing.y) > 3) continue
            val clearSpace = (0..2).all { yOff ->
                val st = targetLevel.getBlockState(surf.above(yOff))
                st.isAir || st.canBeReplaced()
            }
            if (clearSpace) {
                chosenDx = dx
                chosenDz = dz
                gatePos = surf
                break
            }
        }
        val finalPos = gatePos ?: BlockPos(landing.x, landing.y, landing.z - 2)
        val safePad = if (padState.isAir) Blocks.STONE.defaultBlockState() else padState

        val belowGate = finalPos.below()
        val belowState = targetLevel.getBlockState(belowGate)
        if (belowState.isAir || !belowState.fluidState.isEmpty) {
            targetLevel.setBlockAndUpdate(belowGate, safePad)
        }
        val bridgePos = BlockPos(landing.x + chosenDx / 2, finalPos.y - 1, landing.z + chosenDz / 2)
        val bridgeState = targetLevel.getBlockState(bridgePos)
        if (bridgeState.isAir || !bridgeState.fluidState.isEmpty) {
            targetLevel.setBlockAndUpdate(bridgePos, safePad)
        }
        for (yOff in 0..2) {
            val p = finalPos.above(yOff)
            if (!targetLevel.getBlockState(p).isAir) {
                targetLevel.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState())
            }
        }

        val gateFacing = when {
            chosenDx > 0 -> Direction.WEST
            chosenDx < 0 -> Direction.EAST
            chosenDz > 0 -> Direction.NORTH
            else -> Direction.SOUTH
        }
        val gateBlockState = Miehex_revolutionBlocks.REALM_KEYSTONE.get().defaultBlockState()
            .setValue(RealmKeystoneBlock.LIGHT, KeystonePhase.OPEN.lightLevel)
            .setValue(RealmKeystoneBlock.FACING, gateFacing)
        if (!targetLevel.setBlockAndUpdate(finalPos, gateBlockState)) {
            return null
        }
        val returnBe = targetLevel.getBlockEntity(finalPos) as? RealmKeystoneBlockEntity ?: return null
        returnBe.configureAsReturnGate(
            sourceDimId = sourceDimId,
            sourcePos = sourcePos,
            realmDimId = realmDimId,
            bp = blueprint,
            owner = ownerUuid,
            radius = builtRadius,
        )
        return finalPos
    }

    fun surfaceAt(level: ServerLevel, x: Int, z: Int): BlockPos? {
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
