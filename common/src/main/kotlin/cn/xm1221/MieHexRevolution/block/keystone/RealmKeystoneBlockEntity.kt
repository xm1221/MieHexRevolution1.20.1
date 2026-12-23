package cn.xm1221.MieHexRevolution.block.keystone

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.xplat.IXplatAbstractions
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmGateAnchor
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.RealmPortalSupport
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.min

enum class SealBiomeResult {
    ADDED,
    DUPLICATE,
    FULL,
    LOCKED,
}

enum class KeystonePhase(val lightLevel: Int) {
    CONFIGURING(7),
    INCUBATING(12),
    READY(15),
    OPEN(15),
    ;

    companion object {
        fun fromName(name: String): KeystonePhase =
            entries.firstOrNull { it.name == name } ?: CONFIGURING
    }
}

/**
 * Physical/spell-hybrid World Keystone storing terrain noise channels, sealed biome spirits,
 * proportional material/media contribution ledgers, incubation timer, and the open dimensional gate.
 */
class RealmKeystoneBlockEntity(
    type: BlockEntityType<*>,
    pos: BlockPos,
    state: BlockState,
) : BlockEntity(type, pos, state), WorldlyContainer, RealmGateAnchor {

    var blueprint: RealmBlueprint = RealmBlueprint()
        private set
    var targetRadius: Int = 0
        private set
    var builtRadius: Int = -1
        private set
    var linkedDimId: ResourceLocation? = null
        private set
    var ownerUuid: UUID? = null
        private set
    var phase: KeystonePhase = KeystonePhase.CONFIGURING
        private set
    var suppliedMaterials: LinkedHashMap<ResourceLocation, Int> = LinkedHashMap()
        private set
    var suppliedMedia: Long = 0L
        private set
    var incubationTicks: Int = 0
        private set
    var lastAbsorbGameTime: Long = 0L
        private set
    var lastAbsorbRgb: Int = 0x7CE8FF
        private set
    var isReturnGate: Boolean = false
        private set
    var returnTargetDimId: ResourceLocation? = null
        private set
    var returnTargetPos: BlockPos? = null
        private set
    var returnGatePlaced: Boolean = false
        private set

    private var pendingInput: ItemStack = ItemStack.EMPTY
    private var serverTickCounter: Int = 0

    private var cachedReqBlueprint: RealmBlueprint? = null
    private var cachedReqBuiltRadius: Int = Int.MIN_VALUE
    private var cachedReqTargetRadius: Int = Int.MIN_VALUE
    private var cachedReqConfig: Miehex_revolutionServerConfig.ServerConfig? = null
    private var cachedReqValue: RealmKeystoneCost.KeystoneRequirement? = null

    val isCreated: Boolean get() = !isReturnGate && builtRadius >= 0 && linkedDimId != null

    val hasOpenGate: Boolean get() = isCreated || (isReturnGate && returnTargetDimId != null)

    fun currentRequirement(): RealmKeystoneCost.KeystoneRequirement {
        if (isReturnGate) {
            return EMPTY_REQUIREMENT
        }
        val cfg = Miehex_revolutionServerConfig.config
        val cached = cachedReqValue
        if (cached != null &&
            cachedReqBlueprint == blueprint &&
            cachedReqBuiltRadius == builtRadius &&
            cachedReqTargetRadius == targetRadius &&
            cachedReqConfig === cfg
        ) {
            return cached
        }
        val computed = RealmKeystoneCost.compute(blueprint, builtRadius, targetRadius, cfg)
        cachedReqBlueprint = blueprint
        cachedReqBuiltRadius = builtRadius
        cachedReqTargetRadius = targetRadius
        cachedReqConfig = cfg
        cachedReqValue = computed
        return computed
    }

    fun remainingMedia(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Long =
        (req.mediaCost - suppliedMedia).coerceAtLeast(0L)

    fun remainingFor(
        blockId: ResourceLocation,
        req: RealmKeystoneCost.KeystoneRequirement = currentRequirement(),
    ): Int {
        val needed = req.materials[blockId] ?: 0
        val have = suppliedMaterials[blockId] ?: 0
        return (needed - have).coerceAtLeast(0)
    }

    fun allRequirementsSatisfied(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Boolean {
        if (req.isEmpty) return false
        if (suppliedMedia < req.mediaCost) return false
        for ((id, needed) in req.materials) {
            if ((suppliedMaterials[id] ?: 0) < needed) return false
        }
        return true
    }

    fun materialProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (req.isEmpty) return if (isCreated) 1f else 0f
        val totalMat = req.materials.values.sum()
        if (totalMat <= 0) return 1f
        val suppliedMat = req.materials.entries.sumOf { (id, needed) ->
            min(suppliedMaterials[id] ?: 0, needed)
        }
        return (suppliedMat.toFloat() / totalMat.toFloat()).coerceIn(0f, 1f)
    }

    fun mediaProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (req.isEmpty) return if (isCreated) 1f else 0f
        if (req.mediaCost <= 0L) return 1f
        return (suppliedMedia.toDouble() / req.mediaCost.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun overallProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (phase == KeystonePhase.READY || phase == KeystonePhase.OPEN) return 1f
        if (req.isEmpty) return if (isCreated) 1f else 0f
        val fill = materialProgress(req) * 0.65f + mediaProgress(req) * 0.35f
        return if (phase == KeystonePhase.INCUBATING) {
            val inc = (incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            0.75f + 0.25f * inc
        } else {
            fill * 0.75f
        }
    }

    fun primaryAccentRgb(): Int =
        RealmPortalSupport.primaryAccentRgb(blueprint)

    fun secondaryAccentRgb(): Int =
        RealmPortalSupport.secondaryAccentRgb(blueprint)

    // === Spell & Interaction Mutators ===

    data class FeedResult(
        val consumedCount: Int,
        val mediaAdded: Long,
        val matchedBlockId: ResourceLocation? = null,
        val label: Component? = null,
    ) {
        val accepted: Boolean get() = consumedCount > 0 || mediaAdded > 0L
    }

    fun configureAsReturnGate(
        sourceDimId: ResourceLocation,
        sourcePos: BlockPos,
        realmDimId: ResourceLocation,
        bp: RealmBlueprint,
        owner: UUID?,
        radius: Int,
    ) {
        isReturnGate = true
        returnTargetDimId = sourceDimId
        returnTargetPos = sourcePos
        linkedDimId = realmDimId
        blueprint = bp
        ownerUuid = owner
        builtRadius = radius.coerceAtLeast(0)
        targetRadius = radius.coerceAtLeast(0)
        phase = KeystonePhase.OPEN
        suppliedMaterials.clear()
        suppliedMedia = 0L
        incubationTicks = 0
        cachedReqValue = null
        markDirtyAndSync()
    }

    @Suppress("UNUSED_PARAMETER")
    fun initializeOnPlace(owner: UUID?, worldSeed: Long, pos: BlockPos) {
        ownerUuid = owner
        markDirtyAndSync()
    }

    fun canAcceptItem(stack: ItemStack): Boolean {
        if (isReturnGate || stack.isEmpty || phase != KeystonePhase.CONFIGURING) return false
        val req = currentRequirement()
        if (req.isEmpty) return false
        val needMedia = remainingMedia(req)
        if (needMedia > 0L) {
            if (RealmKeystoneCost.mediaValueOfItem(stack.item) > 0L) return true
            val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
            if (holder != null && holder.canProvide() && holder.media > 0L) return true
        }
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        return req.materials.any { (reqId, need) ->
            (suppliedMaterials[reqId] ?: 0) < need && RealmKeystoneCost.matchesRequirement(reqId, offeredId)
        }
    }

    fun bindNoiseChannel(slot: Int, map: NoiseMap?): Boolean {
        if (isCreated || isReturnGate) return false
        val channel = NoiseChannel.fromSlot(slot) ?: return false
        blueprint = blueprint.withChannel(channel, map)
        resetIncubationIfNeeded()
        markDirtyAndSync()
        return true
    }

    fun configure(radius: Int?, seaLevel: Int?, skyPreset: RealmSkyPreset?) {
        if (isReturnGate) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
        }
        val cfg = Miehex_revolutionServerConfig.config
        val maxR = cfg.maxKeystoneChunkRadius.coerceIn(0, 8)
        if (radius != null) {
            val clamped = radius.coerceIn(0, maxR)
            if (isCreated && clamped < builtRadius) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.INVALID_RADIUS, "$clamped < $builtRadius")
            }
            if (clamped != targetRadius) {
                targetRadius = clamped
                if (isCreated && clamped > builtRadius && phase == KeystonePhase.OPEN) {
                    phase = KeystonePhase.CONFIGURING
                    incubationTicks = 0
                    suppliedMaterials.clear()
                    suppliedMedia = 0L
                } else if (isCreated && clamped == builtRadius) {
                    phase = KeystonePhase.OPEN
                    incubationTicks = 0
                    suppliedMaterials.clear()
                    suppliedMedia = 0L
                } else {
                    resetIncubationIfNeeded()
                }
            }
        }
        if (!isCreated) {
            if (seaLevel != null) {
                blueprint = blueprint.withSeaLevel(seaLevel)
            }
            if (skyPreset != null) {
                blueprint = blueprint.withSkyPreset(skyPreset)
            }
        }
        markDirtyAndSync()
    }

    fun sealBiomeSpiritAuto(spec: BiomeSpiritSpec): SealBiomeResult {
        if (isCreated || isReturnGate) return SealBiomeResult.LOCKED
        val normalized = if (spec.mode == BiomeSpiritMode.BLANK) {
            spec.upgradeToCustom(level?.server?.registryAccess())
        } else {
            spec
        }
        if (blueprint.hasBiome(normalized)) {
            return SealBiomeResult.DUPLICATE
        }
        if (blueprint.biomes.size >= RealmBlueprint.MAX_BIOMES) {
            return SealBiomeResult.FULL
        }
        blueprint = blueprint.withAutoAddedBiome(normalized)
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = normalized.resolveDisplayColors().skyRgb
        resetIncubationIfNeeded()
        markDirtyAndSync()
        return SealBiomeResult.ADDED
    }

    fun sealBiomeSpirit(spec: BiomeSpiritSpec, anchor: Triple<Double, Double, Double>?): Boolean {
        if (isCreated || isReturnGate) return false
        val normalized = if (spec.mode == BiomeSpiritMode.BLANK) {
            spec.upgradeToCustom(level?.server?.registryAccess())
        } else {
            spec
        }
        val isDup = if (anchor == null) {
            blueprint.isSingleBiome && blueprint.hasBiome(normalized)
        } else {
            blueprint.hasBiome(normalized)
        }
        if (isDup) return false
        if (anchor != null && blueprint.biomes.count { it.climateAnchor != null } >= RealmBlueprint.MAX_BIOMES) {
            return false
        }
        blueprint = if (anchor == null) {
            blueprint.withSingleBiome(normalized)
        } else {
            blueprint.withClimateBiome(normalized, anchor.first, anchor.second, anchor.third)
        }
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = normalized.resolveDisplayColors().skyRgb
        resetIncubationIfNeeded()
        markDirtyAndSync()
        return true
    }

    fun popLastBiomeSpirit(): BiomeSpiritSpec? {
        if (isCreated || isReturnGate || blueprint.biomes.isEmpty()) return null
        val removed = blueprint.biomes.last().spirit
        blueprint = blueprint.copy(biomes = blueprint.biomes.dropLast(1))
        resetIncubationIfNeeded()
        markDirtyAndSync()
        return removed
    }

    /** OP debug helper: fills all required materials & media and transitions to INCUBATING or READY. */
    fun debugFillRequirements(skipIncubation: Boolean): Boolean {
        if (isReturnGate) return false
        val req = currentRequirement()
        if (req.isEmpty && phase == KeystonePhase.OPEN) return false
        for ((id, needed) in req.materials) {
            if (needed > 0) suppliedMaterials[id] = needed
        }
        suppliedMedia = req.mediaCost
        if (skipIncubation) {
            incubationTicks = req.incubationTicks
            phase = KeystonePhase.READY
        } else {
            incubationTicks = 0
            phase = KeystonePhase.INCUBATING
        }
        markDirtyAndSync()
        return true
    }

    /** OP debug helper: clears all sealed biome spirits before realm genesis. */
    fun debugClearBiomes(): Boolean {
        if (isCreated || isReturnGate || blueprint.biomes.isEmpty()) return false
        blueprint = blueprint.copy(biomes = emptyList())
        resetIncubationIfNeeded()
        markDirtyAndSync()
        return true
    }

    fun infuseMedia(amount: Long): Long {
        if (isReturnGate || amount <= 0L) return 0L
        val req = currentRequirement()
        if (req.isEmpty || phase == KeystonePhase.READY || phase == KeystonePhase.OPEN) return 0L
        val need = remainingMedia(req)
        if (need <= 0L) return 0L
        val accepted = min(amount, need)
        suppliedMedia += accepted
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = 0xD2A0FF
        maybeStartIncubation(req)
        markDirtyAndSync()
        return accepted
    }

    fun offerMaterialStack(stack: ItemStack, consumeFromStack: Boolean = true): FeedResult {
        if (stack.isEmpty) return FeedResult(0, 0L)
        val req = currentRequirement()
        if (req.isEmpty || phase == KeystonePhase.READY || phase == KeystonePhase.OPEN) return FeedResult(0, 0L)

        // 1. Raw amethyst media items (dust / shard / charged amethyst)
        val mediaPerItem = RealmKeystoneCost.mediaValueOfItem(stack.item)
        if (mediaPerItem > 0L) {
            val needMedia = remainingMedia(req)
            if (needMedia > 0L) {
                val maxConsume = if (consumeFromStack) {
                    ((needMedia + mediaPerItem - 1L) / mediaPerItem).toInt().coerceAtMost(stack.count)
                } else {
                    ((needMedia + mediaPerItem - 1L) / mediaPerItem).toInt().coerceAtMost(64).coerceAtLeast(1)
                }
                val added = min(needMedia, maxConsume.toLong() * mediaPerItem)
                if (consumeFromStack) stack.shrink(maxConsume)
                suppliedMedia += added
                lastAbsorbGameTime = level?.gameTime ?: 0L
                lastAbsorbRgb = 0xD2A0FF
                maybeStartIncubation(req)
                markDirtyAndSync()
                return FeedResult(maxConsume, added, label = stack.hoverName)
            }
        }

        // 2. Reusable/container Hex Casting media holders (Phial, Battery, Idea Shard, etc.)
        val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
        if (holder != null && holder.canProvide() && holder.media > 0L) {
            val needMedia = remainingMedia(req)
            if (needMedia > 0L) {
                val drain = min(needMedia, holder.media)
                val actuallyWithdrawn = if (consumeFromStack) {
                    holder.withdrawMedia(drain, false)
                } else {
                    drain
                }
                if (actuallyWithdrawn > 0L) {
                    suppliedMedia += actuallyWithdrawn
                    lastAbsorbGameTime = level?.gameTime ?: 0L
                    lastAbsorbRgb = 0xD2A0FF
                    maybeStartIncubation(req)
                    markDirtyAndSync()
                    return FeedResult(0, actuallyWithdrawn, label = stack.hoverName)
                }
            }
        }

        // 3. Required surface / subsurface / base stone materials
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        var consumedTotal = 0
        var lastMatchedId: ResourceLocation? = null
        val itemLabel = stack.hoverName
        for ((requiredId, neededAmount) in req.materials) {
            if (consumeFromStack && stack.isEmpty) break
            val have = suppliedMaterials[requiredId] ?: 0
            val need = neededAmount - have
            if (need <= 0) continue
            if (!RealmKeystoneCost.matchesRequirement(requiredId, offeredId)) continue
            val take = if (consumeFromStack) min(need, stack.count) else min(need, stack.maxStackSize.coerceAtLeast(1))
            if (consumeFromStack) stack.shrink(take)
            suppliedMaterials[requiredId] = have + take
            consumedTotal += take
            lastMatchedId = requiredId
            lastAbsorbGameTime = level?.gameTime ?: 0L
            lastAbsorbRgb = primaryAccentRgb()
            if (!consumeFromStack) break
        }
        if (consumedTotal > 0) {
            maybeStartIncubation(req)
            markDirtyAndSync()
        }
        return FeedResult(consumedTotal, 0L, lastMatchedId, itemLabel)
    }

    private fun maybeStartIncubation(req: RealmKeystoneCost.KeystoneRequirement) {
        if (phase == KeystonePhase.CONFIGURING && allRequirementsSatisfied(req)) {
            phase = KeystonePhase.INCUBATING
            incubationTicks = 0
            level?.let { lvl ->
                lvl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.0f)
                runCatching {
                    IdeaWork.vfxService().play(
                        VfxCue.builder(
                            BuiltinVfxPresets.TERRA_PULSE,
                            lvl.dimension().location(),
                            Vec3.atCenterOf(worldPosition).add(0.0, 1.2, 0.0),
                        )
                            .radius(4.5f)
                            .durationTicks(40)
                            .colorRgb(primaryAccentRgb())
                            .build(),
                    )
                }
            }
        }
    }

    private fun resetIncubationIfNeeded() {
        val req = currentRequirement()
        if (phase == KeystonePhase.READY || phase == KeystonePhase.INCUBATING) {
            if (!allRequirementsSatisfied(req)) {
                phase = if (isCreated && targetRadius <= builtRadius) KeystonePhase.OPEN else KeystonePhase.CONFIGURING
                incubationTicks = 0
            }
        }
    }

    fun performGenesis(
        server: MinecraftServer,
        casterUuid: UUID,
        palette: RealmPalette,
    ): RealmIota {
        val lvl = level ?: throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, "No level")
        if (isReturnGate) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
        }
        if (phase == KeystonePhase.OPEN && targetRadius <= builtRadius) {
            return buildRealmIota(server)
                ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
        }
        if (phase != KeystonePhase.READY) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.KEYSTONE_NOT_READY,
                phase.name.lowercase(),
            )
        }

        if (!isCreated) {
            val actualOwner = ownerUuid ?: casterUuid
            val outcome = RealmPortalSupport.createRealm(
                server = server,
                sourceLevel = lvl,
                sourcePos = worldPosition,
                actualOwner = actualOwner,
                idTag = "ks",
                targetRadius = targetRadius,
                blueprint = blueprint,
                palette = palette,
            )
            ownerUuid = outcome.ownerUuid
            linkedDimId = outcome.dimId
            builtRadius = outcome.builtRadius
            suppliedMaterials.clear()
            suppliedMedia = 0L
            incubationTicks = 0
            phase = KeystonePhase.OPEN
            returnGatePlaced = outcome.returnGatePlaced
            markDirtyAndSync()
        } else {
            val dimId = linkedDimId!!
            val newRadius = RealmPortalSupport.expandExistingRealm(
                server = server,
                sourceLevel = lvl,
                sourcePos = worldPosition,
                dimId = dimId,
                oldRadius = builtRadius,
                targetRadius = targetRadius,
                blueprint = blueprint,
            )
            builtRadius = newRadius
            suppliedMaterials.clear()
            suppliedMedia = 0L
            incubationTicks = 0
            phase = KeystonePhase.OPEN
            markDirtyAndSync()
        }

        return buildRealmIota(server)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
    }

    fun buildRealmIota(server: MinecraftServer): RealmIota? =
        RealmPortalSupport.buildRealmIota(server, linkedDimId, blueprint, ownerUuid, builtRadius)

    fun teleportPlayerThroughGate(player: ServerPlayer, fromWalkIn: Boolean = false): Boolean {
        val server = player.server ?: return false
        val now = server.tickCount.toLong()
        if (!RealmPortalSupport.canTeleportNow(player.uuid, now, fromWalkIn)) return false

        if (isReturnGate) {
            return teleportPlayerReturn(player, now)
        }

        val dimId = linkedDimId ?: return false
        return RealmPortalSupport.teleportIntoRealm(
            player = player,
            sourceLevel = level,
            sourcePos = worldPosition,
            dimId = dimId,
            blueprint = blueprint,
            ownerUuid = ownerUuid,
            builtRadius = builtRadius,
            returnGatePlaced = returnGatePlaced,
            fromWalkIn = fromWalkIn,
        ) {
            returnGatePlaced = true
            markDirtyAndSync()
        }
    }

    private fun teleportPlayerReturn(player: ServerPlayer, nowTick: Long): Boolean {
        val server = player.server ?: return false
        val sourceDimId = returnTargetDimId
        val sourcePos = returnTargetPos
        var sourceLevel = sourceDimId?.let { dimId ->
            val key = ResourceKey.create(Registries.DIMENSION, dimId)
            var lvl = server.getLevel(key)
            if (lvl == null) {
                val dimService = IdeaWork.dimensionService()
                if (dimService.find(dimId) != null) {
                    dimService.mount(dimId)
                    lvl = server.getLevel(key)
                }
            }
            lvl
        }

        if (sourceLevel != null && sourcePos != null && sourceLevel.getBlockEntity(sourcePos) is RealmGateAnchor) {
            val safe = RealmActionSupport.findSafeStandingNear(sourceLevel, sourcePos)
            RealmPortalSupport.recordTeleportCooldown(player.uuid, nowTick)
            player.teleportTo(
                sourceLevel,
                safe.x + 0.5,
                safe.y.toDouble(),
                safe.z + 0.5,
                emptySet<RelativeMovement>(),
                player.yRot,
                player.xRot,
            )
            sourceLevel.playSound(null, safe, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.05f)
            IdeaRealmRuntime.applyRealmTintIfInside(player)
            runCatching {
                IdeaWork.vfxService().play(
                    VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, sourceLevel.dimension().location(), Vec3.atCenterOf(safe))
                        .radius(4.0f)
                        .durationTicks(45)
                        .colorRgb(primaryAccentRgb())
                        .build(),
                )
            }
            return true
        }

        // Origin keystone/astrolabe destroyed or dimension unavailable: fall back to respawn point or Overworld spawn.
        var destLevel = server.overworld()
        val overworldSpawn = destLevel.sharedSpawnPos
        var destPos = RealmActionSupport.surfaceAt(destLevel, overworldSpawn.x, overworldSpawn.z) ?: overworldSpawn

        val respawnLevel = server.getLevel(player.respawnDimension)
        val respawnPos = player.respawnPosition
        if (respawnLevel != null && respawnPos != null && respawnLevel.dimension() != player.level().dimension()) {
            val found = Player.findRespawnPositionAndUseSpawnBlock(
                respawnLevel,
                respawnPos,
                player.respawnAngle,
                player.isRespawnForced,
                true,
            )
            destLevel = respawnLevel
            destPos = if (found.isPresent) {
                val vec = found.get()
                BlockPos.containing(vec.x, vec.y, vec.z)
            } else {
                RealmActionSupport.findSafeStandingNear(respawnLevel, respawnPos)
            }
        }

        RealmPortalSupport.recordTeleportCooldown(player.uuid, nowTick)
        player.teleportTo(
            destLevel,
            destPos.x + 0.5,
            destPos.y.toDouble(),
            destPos.z + 0.5,
            emptySet<RelativeMovement>(),
            player.yRot,
            player.xRot,
        )
        destLevel.playSound(null, destPos, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 0.95f)
        IdeaRealmRuntime.applyRealmTintIfInside(player)
        player.displayClientMessage(
            Component.translatable("miehex_revolution.keystone.return.fallback")
                .withStyle(ChatFormatting.YELLOW),
            true,
        )
        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, destLevel.dimension().location(), Vec3.atCenterOf(destPos))
                    .radius(4.0f)
                    .durationTicks(45)
                    .colorRgb(primaryAccentRgb())
                    .build(),
            )
        }
        return true
    }

    fun sendCompactStatusActionbar(player: Player) {
        if (isReturnGate) {
            val destDim = returnTargetDimId?.toString() ?: "minecraft:overworld"
            val destPos = returnTargetPos
            val msg = if (destPos != null) {
                Component.translatable("miehex_revolution.keystone.return.target", destDim, destPos.x, destPos.y, destPos.z)
                    .withStyle(ChatFormatting.AQUA)
            } else {
                Component.translatable("miehex_revolution.keystone.return.header")
                    .withStyle(ChatFormatting.AQUA)
            }
            player.displayClientMessage(msg, true)
            return
        }
        val req = currentRequirement()
        val phaseComp = Component.translatable("miehex_revolution.keystone.phase.${phase.name.lowercase()}")
        val chunks = FiniteChunkMath.chunksForRadius(targetRadius)
        val pct = (overallProgress(req) * 100f).toInt().coerceIn(0, 100)
        val msg = Component.translatable(
            "miehex_revolution.keystone.status.compact",
            phaseComp,
            chunks,
            buildProgressBar(pct),
            pct,
        ).withStyle(
            when (phase) {
                KeystonePhase.READY -> ChatFormatting.GOLD
                KeystonePhase.INCUBATING -> ChatFormatting.YELLOW
                KeystonePhase.OPEN -> ChatFormatting.AQUA
                KeystonePhase.CONFIGURING -> ChatFormatting.LIGHT_PURPLE
            },
        )
        player.displayClientMessage(msg, true)
    }

    fun sendUnneededItemHint(player: Player) {
        val req = currentRequirement()
        val firstMissing = req.materials.entries.firstOrNull { (id, need) -> (suppliedMaterials[id] ?: 0) < need }
        if (firstMissing != null) {
            val blockName = BuiltInRegistries.BLOCK.getOptional(firstMissing.key)
                .map { it.name }
                .orElseGet { Component.literal(firstMissing.key.path) }
            val have = suppliedMaterials[firstMissing.key] ?: 0
            player.displayClientMessage(
                Component.translatable("miehex_revolution.keystone.hint.unneeded", blockName, have, firstMissing.value)
                    .withStyle(ChatFormatting.YELLOW),
                true,
            )
        } else if (remainingMedia(req) > 0L) {
            val needDust = (remainingMedia(req) + MediaConstants.DUST_UNIT - 1L) / MediaConstants.DUST_UNIT
            player.displayClientMessage(
                Component.translatable("miehex_revolution.keystone.hint.need_media", needDust)
                    .withStyle(ChatFormatting.LIGHT_PURPLE),
                true,
            )
        } else {
            sendCompactStatusActionbar(player)
        }
    }

    private fun buildProgressBar(pct: Int): String {
        val filled = (pct / 10).coerceIn(0, 10)
        return "[" + "█".repeat(filled) + "░".repeat(10 - filled) + "]"
    }

    // === Tick ===

    fun serverTick(level: Level, pos: BlockPos, state: BlockState) {
        serverTickCounter++

        if (!pendingInput.isEmpty && phase == KeystonePhase.CONFIGURING) {
            val result = offerMaterialStack(pendingInput)
            if (result.accepted) setChanged()
        }

        val req = currentRequirement()

        // State machine transitions
        if (!isReturnGate) {
            if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
                maybeStartIncubation(req)
                markDirtyAndSync()
            } else if (phase == KeystonePhase.INCUBATING) {
                if (req.isEmpty || !allRequirementsSatisfied(req)) {
                    phase = if (isCreated && targetRadius <= builtRadius) KeystonePhase.OPEN else KeystonePhase.CONFIGURING
                    incubationTicks = 0
                    markDirtyAndSync()
                } else {
                    incubationTicks++
                    if (incubationTicks >= req.incubationTicks) {
                        phase = KeystonePhase.READY
                        level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 1.25f)
                        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.1f)
                        runCatching {
                            IdeaWork.vfxService().play(
                                VfxCue.builder(
                                    BuiltinVfxPresets.GENESIS_BLOOM,
                                    level.dimension().location(),
                                    Vec3.atCenterOf(pos).add(0.0, 1.4, 0.0),
                                )
                                    .radius(5.0f)
                                    .durationTicks(50)
                                    .colorRgb(primaryAccentRgb())
                                    .build(),
                            )
                        }
                        markDirtyAndSync()
                    } else if (incubationTicks % 10 == 0) {
                        markDirtyAndSync()
                    }
                }
            }
        }

        // Active gate portal detection (shared cross-dimension cooldown prevents bounce loops)
        if (hasOpenGate && serverTickCounter % 4 == 0) {
            val server = level.server ?: return
            val gateBox = AABB(
                pos.x - 0.35, pos.y + 0.85, pos.z - 0.35,
                pos.x + 1.35, pos.y + 3.4, pos.z + 1.35,
            )
            val now = server.tickCount.toLong()
            RealmPortalSupport.pruneStaleCooldowns(now)
            val players = level.getEntitiesOfClass(ServerPlayer::class.java, gateBox)
            for (player in players) {
                teleportPlayerThroughGate(player, fromWalkIn = true)
            }
        }

        // Keep block light synchronized with phase
        val desiredLight = phase.lightLevel
        if (state.hasProperty(RealmKeystoneBlock.LIGHT) && state.getValue(RealmKeystoneBlock.LIGHT) != desiredLight) {
            level.setBlock(pos, state.setValue(RealmKeystoneBlock.LIGHT, desiredLight), Block.UPDATE_ALL)
        }
    }

    // === WorldlyContainer (virtual 1-slot hopper/pipe feeder) ===

    override fun getSlotsForFace(side: Direction): IntArray = intArrayOf(0)

    override fun canPlaceItemThroughFace(index: Int, stack: ItemStack, dir: Direction?): Boolean =
        index == 0 && canPlaceItem(index, stack)

    override fun canTakeItemThroughFace(index: Int, stack: ItemStack, dir: Direction): Boolean = false

    override fun canPlaceItem(index: Int, stack: ItemStack): Boolean =
        index == 0 && canAcceptItem(stack)

    override fun getContainerSize(): Int = 1

    override fun isEmpty(): Boolean = pendingInput.isEmpty

    override fun getItem(slot: Int): ItemStack = if (slot == 0) pendingInput else ItemStack.EMPTY

    override fun removeItem(slot: Int, amount: Int): ItemStack {
        if (slot != 0 || pendingInput.isEmpty || amount <= 0) return ItemStack.EMPTY
        val split = pendingInput.split(amount)
        setChanged()
        return split
    }

    override fun removeItemNoUpdate(slot: Int): ItemStack {
        if (slot != 0) return ItemStack.EMPTY
        val prev = pendingInput
        pendingInput = ItemStack.EMPTY
        return prev
    }

    override fun setItem(slot: Int, stack: ItemStack) {
        if (slot != 0) return
        val copy = stack.copy()
        if (phase == KeystonePhase.CONFIGURING) {
            offerMaterialStack(copy)
        }
        pendingInput = if (copy.isEmpty) ItemStack.EMPTY else copy
        setChanged()
    }

    override fun stillValid(player: Player): Boolean = false

    override fun clearContent() {
        pendingInput = ItemStack.EMPTY
        setChanged()
    }

    fun drainPendingInput(): ItemStack {
        val out = pendingInput
        pendingInput = ItemStack.EMPTY
        return out
    }

    // === NBT & Sync ===

    fun markDirtyAndSync() {
        setChanged()
        val lvl = level ?: return
        if (lvl.isClientSide) return
        val st = lvl.getBlockState(worldPosition)
        lvl.sendBlockUpdated(worldPosition, st, st, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(tag: CompoundTag) {
        super.saveAdditional(tag)
        tag.put(KEY_BLUEPRINT, blueprint.toTag())
        tag.putInt(KEY_TARGET_RADIUS, targetRadius)
        tag.putInt(KEY_BUILT_RADIUS, builtRadius)
        linkedDimId?.let { tag.putString(KEY_DIM, it.toString()) }
        ownerUuid?.let { tag.putUUID(KEY_OWNER, it) }
        tag.putString(KEY_PHASE, phase.name)
        val matsTag = CompoundTag()
        for ((id, amount) in suppliedMaterials) {
            if (amount > 0) matsTag.putInt(id.toString(), amount)
        }
        tag.put(KEY_MATERIALS, matsTag)
        tag.putLong(KEY_MEDIA, suppliedMedia)
        tag.putInt(KEY_INCUBATION, incubationTicks)
        tag.putLong(KEY_ABSORB_TIME, lastAbsorbGameTime)
        tag.putInt(KEY_ABSORB_RGB, lastAbsorbRgb)
        if (!pendingInput.isEmpty) {
            tag.put(KEY_PENDING, pendingInput.save(CompoundTag()))
        }
        if (isReturnGate) {
            tag.putBoolean(KEY_IS_RETURN_GATE, true)
        }
        returnTargetDimId?.let { tag.putString(KEY_RETURN_DIM, it.toString()) }
        returnTargetPos?.let { tag.putLong(KEY_RETURN_POS, it.asLong()) }
        if (returnGatePlaced) {
            tag.putBoolean(KEY_RETURN_GATE_PLACED, true)
        }
    }

    override fun load(tag: CompoundTag) {
        super.load(tag)
        if (tag.contains(KEY_BLUEPRINT, Tag.TAG_COMPOUND.toInt())) {
            val parsed = RealmBlueprint.fromTag(tag.getCompound(KEY_BLUEPRINT))
            if (parsed == null) {
                Miehex_revolution.LOGGER.warn(
                    "Failed to deserialize RealmBlueprint at {}; falling back to empty blueprint",
                    worldPosition,
                )
                blueprint = RealmBlueprint()
            } else {
                blueprint = parsed
            }
        }
        targetRadius = tag.getInt(KEY_TARGET_RADIUS).coerceIn(0, 8)
        builtRadius = if (tag.contains(KEY_BUILT_RADIUS)) tag.getInt(KEY_BUILT_RADIUS) else -1
        linkedDimId = if (tag.contains(KEY_DIM)) ResourceLocation.tryParse(tag.getString(KEY_DIM)) else null
        ownerUuid = if (tag.hasUUID(KEY_OWNER)) tag.getUUID(KEY_OWNER) else null
        phase = KeystonePhase.fromName(tag.getString(KEY_PHASE))
        suppliedMaterials = LinkedHashMap()
        if (tag.contains(KEY_MATERIALS, Tag.TAG_COMPOUND.toInt())) {
            val matsTag = tag.getCompound(KEY_MATERIALS)
            for (k in matsTag.allKeys) {
                val id = ResourceLocation.tryParse(k) ?: continue
                val amt = matsTag.getInt(k)
                if (amt > 0) suppliedMaterials[id] = amt
            }
        }
        suppliedMedia = tag.getLong(KEY_MEDIA).coerceAtLeast(0L)
        incubationTicks = tag.getInt(KEY_INCUBATION).coerceAtLeast(0)
        lastAbsorbGameTime = tag.getLong(KEY_ABSORB_TIME)
        lastAbsorbRgb = if (tag.contains(KEY_ABSORB_RGB)) tag.getInt(KEY_ABSORB_RGB) else 0x7CE8FF
        pendingInput = if (tag.contains(KEY_PENDING, Tag.TAG_COMPOUND.toInt())) {
            ItemStack.of(tag.getCompound(KEY_PENDING))
        } else {
            ItemStack.EMPTY
        }
        isReturnGate = tag.getBoolean(KEY_IS_RETURN_GATE)
        returnTargetDimId = if (tag.contains(KEY_RETURN_DIM)) ResourceLocation.tryParse(tag.getString(KEY_RETURN_DIM)) else null
        returnTargetPos = if (tag.contains(KEY_RETURN_POS)) BlockPos.of(tag.getLong(KEY_RETURN_POS)) else null
        returnGatePlaced = tag.getBoolean(KEY_RETURN_GATE_PLACED)
        cachedReqValue = null
    }

    override fun getUpdateTag(): CompoundTag = CompoundTag().also(::saveAdditional)

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> =
        ClientboundBlockEntityDataPacket.create(this)

    companion object {
        private const val KEY_BLUEPRINT = "blueprint"
        private const val KEY_TARGET_RADIUS = "targetRadius"
        private const val KEY_BUILT_RADIUS = "builtRadius"
        private const val KEY_DIM = "linkedDim"
        private const val KEY_OWNER = "owner"
        private const val KEY_PHASE = "phase"
        private const val KEY_MATERIALS = "materials"
        private const val KEY_MEDIA = "media"
        private const val KEY_INCUBATION = "incubation"
        private const val KEY_ABSORB_TIME = "absorbTime"
        private const val KEY_ABSORB_RGB = "absorbRgb"
        private const val KEY_PENDING = "pending"
        private const val KEY_IS_RETURN_GATE = "isReturnGate"
        private const val KEY_RETURN_DIM = "returnDim"
        private const val KEY_RETURN_POS = "returnPos"
        private const val KEY_RETURN_GATE_PLACED = "returnGatePlaced"

        private val EMPTY_REQUIREMENT = RealmKeystoneCost.KeystoneRequirement(0, emptyMap(), 0L, 0)

        fun clearTeleportCooldowns() {
            RealmPortalSupport.clearTeleportCooldowns()
        }
    }
}
