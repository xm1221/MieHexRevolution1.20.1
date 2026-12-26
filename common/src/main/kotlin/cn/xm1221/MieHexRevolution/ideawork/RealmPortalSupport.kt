package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTransitionS2C
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import cn.xm1221.ideawork.api.dimension.DimensionLifetime
import cn.xm1221.ideawork.api.dimension.DimensionPreset
import cn.xm1221.ideawork.api.dimension.DimensionSpec
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.tags.BlockTags
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * Marker interface for block entities that anchor a two-way spatial portal (Keystone)
 * so return gates recognize valid anchor blocks when returning from an Idea Realm.
 */
interface RealmGateAnchor

/**
 * Unified Nether-Portal-style gate forcing, dwell tracking, cross-dimension player & entity
 * transfer, and realm lifecycle helpers for [RealmKeystoneBlockEntity].
 */
object RealmPortalSupport {
    const val SURVIVAL_DWELL_TICKS = 60
    const val CREATIVE_DWELL_TICKS = 15
    const val ENTITY_DWELL_TICKS = 10
    /** Ticks an entity must stay completely outside ANY rift box after arriving before re-entry is allowed (vanilla Nether-Portal rule). */
    const val EXIT_CLEAR_TICKS = 10L
    private const val STALE_LOCK_PRUNE_TICKS = 600L

    private data class DwellState(
        val gateKey: Long,
        var ticks: Int,
        var lastSeenTick: Long,
    )

    /**
     * Vanilla Nether-Portal-style exit lock: maps each recently-teleported entity UUID to the last
     * server tick it was observed inside a rift box. Stays locked indefinitely while the entity
     * remains on the arrival gate (even during long cinematics or AFK), and unlocks cleanly once
     * the entity steps completely out of the rift box for [EXIT_CLEAR_TICKS] ticks.
     */
    private val PORTAL_EXIT_LOCK = ConcurrentHashMap<UUID, Long>()
    private val ENTITY_DWELL = ConcurrentHashMap<UUID, DwellState>()

    /**
     * Canonical trigger volume strictly above the Keystone pedestal (`x/z` inset `0.05`, `y >= pos.y + 0.95`).
     * Stepping/standing ON TOP of the Keystone inside the floating rift triggers dwell; standing on
     * the floor beside the Keystone (to open GUI, feed blocks, or cast spells) NEVER intersects it.
     */
    fun riftTriggerBox(pos: BlockPos, isStructureFormed: Boolean): AABB {
        val inset = 0.05
        val top = if (isStructureFormed) 3.65 else 3.40
        return AABB(
            pos.x + inset, pos.y + 0.95, pos.z + inset,
            pos.x + 1.0 - inset, pos.y + top, pos.z + 1.0 - inset,
        )
    }

    fun clearTeleportCooldowns() {
        PORTAL_EXIT_LOCK.clear()
        ENTITY_DWELL.clear()
    }

    fun pruneStaleCooldowns(nowTick: Long) {
        PORTAL_EXIT_LOCK.entries.removeIf { nowTick - it.value > STALE_LOCK_PRUNE_TICKS }
        ENTITY_DWELL.entries.removeIf { nowTick - it.value.lastSeenTick > 40L }
    }

    fun canTeleportNow(entityUuid: UUID, nowTick: Long, @Suppress("UNUSED_PARAMETER") isPlayer: Boolean): Boolean {
        val lastInside = PORTAL_EXIT_LOCK[entityUuid] ?: return true
        return nowTick - lastInside > EXIT_CLEAR_TICKS
    }

    fun recordTeleportCooldown(entityUuid: UUID, nowTick: Long) {
        PORTAL_EXIT_LOCK[entityUuid] = nowTick
        ENTITY_DWELL.remove(entityUuid)
    }

    fun requiredDwellTicks(entity: Entity): Int = when {
        entity is ServerPlayer && entity.abilities.instabuild -> CREATIVE_DWELL_TICKS
        entity is ServerPlayer -> SURVIVAL_DWELL_TICKS
        else -> ENTITY_DWELL_TICKS
    }

    /**
     * Nether-Portal-style per-tick dwell accumulator for any entity standing inside a gate's rift.
     * While exit-locked after arriving on a portal, refreshes the lock every tick the entity stays
     * in the rift so it can never ping-pong back; once the entity steps off for [EXIT_CLEAR_TICKS]
     * ticks and returns, dwell begins immediately.
     */
    fun tickEntityDwell(entity: Entity, gatePos: BlockPos, nowTick: Long): Boolean {
        val uuid = entity.uuid
        val isPlayer = entity is ServerPlayer
        val lastLockedTick = PORTAL_EXIT_LOCK[uuid]
        if (lastLockedTick != null) {
            if (nowTick - lastLockedTick <= EXIT_CLEAR_TICKS) {
                // Still inside arrival portal (or hasn't been outside long enough): keep locked!
                PORTAL_EXIT_LOCK[uuid] = nowTick
                ENTITY_DWELL.remove(uuid)
                return false
            }
            // Entity stayed outside the portal for > EXIT_CLEAR_TICKS: unlock for fresh entry!
            PORTAL_EXIT_LOCK.remove(uuid)
        }
        val gateKey = gatePos.asLong()
        val required = requiredDwellTicks(entity)
        val state = ENTITY_DWELL.compute(uuid) { _, prev ->
            if (prev != null && prev.gateKey == gateKey && nowTick - prev.lastSeenTick <= 3L) {
                prev.ticks++
                prev.lastSeenTick = nowTick
                prev
            } else {
                DwellState(gateKey, 1, nowTick)
            }
        }!!

        if (isPlayer && state.ticks in 1 until required && (state.ticks == 1 || state.ticks % 18 == 0)) {
            val pitch = 0.78f + (state.ticks.toFloat() / required.toFloat()) * 0.45f
            entity.level().playSound(
                null,
                gatePos,
                SoundEvents.AMETHYST_BLOCK_RESONATE,
                SoundSource.BLOCKS,
                0.55f,
                pitch,
            )
        }

        if (state.ticks >= required) {
            ENTITY_DWELL.remove(uuid)
            return true
        }
        return false
    }

    fun primaryAccentRgb(blueprint: RealmBlueprint): Int =
        blueprint.effectiveSkyColors().firstOrNull()
            ?: blueprint.biomes.firstOrNull()?.spirit?.resolveDisplayColors()?.skyRgb
            ?: 0x7CE8FF

    fun secondaryAccentRgb(blueprint: RealmBlueprint): Int =
        blueprint.effectiveSkyColors().getOrNull(1)
            ?: blueprint.biomes.getOrNull(1)?.spirit?.resolveDisplayColors()?.surfaceRgb
            ?: blueprint.biomes.firstOrNull()?.spirit?.resolveDisplayColors()?.surfaceRgb
            ?: blueprint.customSkyRgb
            ?: 0xC694FF

    fun resolveLandingPadBlock(bp: RealmBlueprint, fallback: BlockState): BlockState =
        bp.biomes.firstOrNull()?.spirit?.effectiveTopBlockId()
            ?.let { BuiltInRegistries.BLOCK.getOptional(it).orElse(null)?.defaultBlockState() }
            ?.takeIf { !it.isAir }
            ?: fallback

    fun buildRealmIota(
        server: MinecraftServer,
        dimId: ResourceLocation?,
        blueprint: RealmBlueprint,
        ownerUuid: UUID?,
        builtRadius: Int,
    ): RealmIota? {
        if (dimId == null) return null
        val meta = IdeaRealmSavedData.get(server).get(dimId)
        val skyKey = blueprint.effectiveSkyPreset().key
        val accents = blueprint.biomes.take(RealmIota.Data.MAX_ACCENT_COLORS).map {
            it.spirit.resolveDisplayColors().surfaceRgb
        }
        val displayColor = primaryAccentRgb(blueprint)
        val radius = if (builtRadius >= 0) builtRadius else (meta?.chunkRadius ?: 0)
        return RealmIota(
            RealmIota.Data(
                dimId = dimId,
                presetIndex = if (blueprint.isVoid) IdeaStemBuilder.PRESET_VOID else -1,
                ephemeral = false,
                ownerUuid = ownerUuid ?: meta?.ownerUuid ?: net.minecraft.Util.NIL_UUID,
                colorRgb = displayColor,
                infinite = !blueprint.isVoid,
                skyPresetKey = skyKey,
                biomeCount = blueprint.biomes.size,
                accentColors = accents,
                chunkRadius = radius,
            ),
        )
    }

    data class GenesisOutcome(
        val dimId: ResourceLocation,
        val ownerUuid: UUID,
        val builtRadius: Int,
        val returnGatePlaced: Boolean,
    )

    fun createRealm(
        server: MinecraftServer,
        sourceLevel: Level,
        sourcePos: BlockPos,
        actualOwner: UUID,
        idTag: String,
        targetRadius: Int,
        blueprint: RealmBlueprint,
        palette: RealmPalette,
    ): GenesisOutcome {
        RealmActionSupport.checkQuota(server, actualOwner, ephemeral = false)

        val dimId = IdeaRealmRuntime.nextRealmId(server, actualOwner, idTag)
        val finalRadius = targetRadius.coerceIn(0, 8)
        val deferInitialTerrain = !blueprint.isVoid && blueprint.heightMap != null
        val spec = DimensionSpec.builder(dimId)
            .owner(actualOwner)
            .access(AccessMode.PRIVATE)
            .lifetime(DimensionLifetime.PERSISTENT)
            .preset(DimensionPreset.VOID)
            .mountImmediately(true)
            .customStemFactory { srv ->
                IdeaStemBuilder.buildBlueprintStem(
                    srv,
                    palette,
                    blueprint,
                    chunkRadius = if (deferInitialTerrain) -1 else finalRadius,
                )
            }
            .build()

        val res = IdeaWork.dimensionService().create(spec)
        if (!res.isSuccess) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, res.message)
        }

        val dimTypeId = blueprint.effectiveDimensionTypeId()
        val skyColors = blueprint.effectiveSkyColors()
        val customSky = skyColors.firstOrNull()
        val effectivePrimaryRgb = customSky ?: palette.primaryRgb
        val effectiveSkyTint = when {
            skyColors.isNotEmpty() -> 0.88
            blueprint.biomes.isNotEmpty() -> 0.0
            else -> 0.78
        }
        val effectiveCycle = if (blueprint.hasActiveDayCycle()) blueprint.dayCycleTicks else 0L
        val initialTime = blueprint.initialDayTime()

        val saved = IdeaRealmSavedData.get(server)
        val meta = IdeaRealmSavedData.RealmMeta(
            dimId = dimId,
            ownerUuid = actualOwner,
            presetIndex = if (blueprint.isVoid) IdeaStemBuilder.PRESET_VOID else -1,
            ephemeral = false,
            infinite = !blueprint.isVoid,
            primaryRgb = effectivePrimaryRgb,
            secondaryRgb = palette.secondaryRgb,
            skyTintStrength = effectiveSkyTint,
            seedItemId = null,
            dimensionTypeId = dimTypeId,
            blueprintTag = blueprint.toTag(),
            worldSeed = server.overworld().seed xor dimId.hashCode().toLong(),
            ephemeralExpireServerTick = -1L,
            chunkRadius = finalRadius,
            initialGenesisCompleted = !deferInitialTerrain,
            skyColors = skyColors,
            dayCycleTicks = effectiveCycle,
            currentDayTime = initialTime,
            returnGatePos = null,
        )
        saved.put(meta)
        IdeaRealmRuntime.initializeRealmClock(dimId, initialTime, effectiveCycle)

        var returnGatePlaced = false
        val targetLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimId))
        if (targetLevel != null) {
            IdeaRealmRuntime.applyRealmWorldBorder(targetLevel, finalRadius, syncPlayers = false)
            val padState = resolveLandingPadBlock(blueprint, palette.surfaceBlock)
            val gateInfo = ensureRealmReturnGate(
                server = server,
                targetLevel = targetLevel,
                dimId = dimId,
                blueprint = blueprint,
                padState = padState,
                sourceDimId = sourceLevel.dimension().location(),
                sourcePos = sourcePos,
                ownerUuid = actualOwner,
                builtRadius = finalRadius,
            )
            returnGatePlaced = gateInfo != null
        }

        return GenesisOutcome(
            dimId = dimId,
            ownerUuid = actualOwner,
            builtRadius = finalRadius,
            returnGatePlaced = returnGatePlaced,
        )
    }

    /**
     * Nether-Portal-style `PortalForcer`: finds the existing Return Gate in [targetLevel] (using
     * persisted `meta.returnGatePos` or a clean local scan), or constructs a tidy 3×3 foundation
     * + carved 3×4×3 air chamber + Return Gate Keystone inside chunk `(0, 0)` facing outward onto
     * the arrival pad. Always returns `(gatePos, facing)` so every arrival lands predictably right
     * in front of the Return Gate.
     */
    fun ensureRealmReturnGate(
        server: MinecraftServer,
        targetLevel: ServerLevel,
        dimId: ResourceLocation,
        blueprint: RealmBlueprint,
        padState: BlockState,
        sourceDimId: ResourceLocation?,
        sourcePos: BlockPos?,
        ownerUuid: UUID?,
        builtRadius: Int,
    ): Pair<BlockPos, Direction>? {
        val saved = IdeaRealmSavedData.get(server)
        val meta = saved.get(dimId)

        // 1. Check persisted return gate position first (PortalForcer.findPortalAround equivalent)
        meta?.returnGatePos?.let { knownPos ->
            val be = targetLevel.getBlockEntity(knownPos) as? RealmKeystoneBlockEntity
            if (be != null && be.isReturnGate) {
                val st = targetLevel.getBlockState(knownPos)
                val facing = if (st.hasProperty(RealmKeystoneBlock.FACING)) st.getValue(RealmKeystoneBlock.FACING) else Direction.SOUTH
                ensureGatePadAndClearance(targetLevel, knownPos, facing, padState)
                return knownPos to facing
            }
        }

        // 2. Fallback scan around chunk (0, 0) center for any existing return gate
        val scanCenter = BlockPos(8, meta?.returnGatePos?.y ?: RealmBlueprint.DEFAULT_SEA_LEVEL, 8)
        for (dy in -24..24) {
            val y = (scanCenter.y + dy).coerceIn(targetLevel.minBuildHeight + 2, targetLevel.maxBuildHeight - 6)
            for (dx in -6..6) {
                for (dz in -6..6) {
                    val p = BlockPos(8 + dx, y, 8 + dz)
                    val be = targetLevel.getBlockEntity(p) as? RealmKeystoneBlockEntity
                    if (be != null && be.isReturnGate) {
                        val st = targetLevel.getBlockState(p)
                        val facing = if (st.hasProperty(RealmKeystoneBlock.FACING)) st.getValue(RealmKeystoneBlock.FACING) else Direction.SOUTH
                        if (meta != null) saved.put(meta.copy(returnGatePos = p))
                        ensureGatePadAndClearance(targetLevel, p, facing, padState)
                        return p to facing
                    }
                }
            }
        }

        // 3. Create a fresh Nether-Portal-style Return Gate centered at (8, padY, 8) with a
        // symmetrical 3×3 foundation pad strictly inside chunk (0, 0).
        val padY = chooseArrivalPadY(targetLevel, blueprint)
        val gateFacing = Direction.SOUTH
        val gatePos = BlockPos(8, padY, 8)

        ensureGatePadAndClearance(targetLevel, gatePos, gateFacing, padState)

        val gateBlockState = Miehex_revolutionBlocks.REALM_KEYSTONE.get().defaultBlockState()
            .setValue(RealmKeystoneBlock.LIGHT, KeystonePhase.OPEN.lightLevel)
            .setValue(RealmKeystoneBlock.FACING, gateFacing)
        if (!targetLevel.setBlockAndUpdate(gatePos, gateBlockState)) {
            return null
        }
        val returnBe = targetLevel.getBlockEntity(gatePos) as? RealmKeystoneBlockEntity ?: return null
        returnBe.configureAsReturnGate(
            sourceDimId = sourceDimId ?: Level.OVERWORLD.location(),
            sourcePos = sourcePos ?: server.overworld().sharedSpawnPos,
            realmDimId = dimId,
            bp = blueprint,
            owner = ownerUuid,
            radius = builtRadius.coerceAtLeast(0),
        )
        if (meta != null) {
            saved.put(meta.copy(returnGatePos = gatePos))
        }
        return gatePos to gateFacing
    }

    /**
     * Guarantees a symmetrical 3×3 floor pad directly centered under [gatePos] and a carved 3×4×3
     * air chamber above it (keeping the gate block itself intact and its `above(1..3)` unobstructed)
     * so travelers arriving directly on top of the gate can step off cleanly in any direction.
     */
    fun ensureGatePadAndClearance(
        level: ServerLevel,
        gatePos: BlockPos,
        @Suppress("UNUSED_PARAMETER") facing: Direction,
        padState: BlockState,
    ) {
        val padY = gatePos.y - 1
        val safeFill = if (padState.isAir || !padState.fluidState.isEmpty) Blocks.STONE.defaultBlockState() else padState
        val trim = Blocks.POLISHED_DEEPSLATE.defaultBlockState()

        // Symmetrical 3×3 foundation centered directly underneath gatePos
        for (dx in -1..1) {
            for (dz in -1..1) {
                val floorPos = BlockPos(gatePos.x + dx, padY, gatePos.z + dz)
                val isRim = abs(dx) == 1 || abs(dz) == 1
                val cur = level.getBlockState(floorPos)
                if (cur.isAir || !cur.fluidState.isEmpty || cur.`is`(BlockTags.LEAVES)) {
                    level.setBlockAndUpdate(floorPos, if (isRim) trim else safeFill)
                }
            }
        }
        // Always ensure solid deepslate directly underneath the Keystone pedestal itself
        val underGate = gatePos.below()
        if (level.getBlockState(underGate).isAir || !level.getBlockState(underGate).fluidState.isEmpty) {
            level.setBlockAndUpdate(underGate, trim)
        }

        // Carve clean 3×4×3 air chamber around and above the gate (leaving the gate block itself intact)
        for (dx in -1..1) {
            for (dz in -1..1) {
                for (dy in 0..3) {
                    val p = BlockPos(gatePos.x + dx, gatePos.y + dy, gatePos.z + dz)
                    if (p == gatePos) continue
                    val st = level.getBlockState(p)
                    if (!st.isAir && st.block !is RealmKeystoneBlock) {
                        level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState())
                    }
                }
            }
        }
    }

    private fun chooseArrivalPadY(level: ServerLevel, blueprint: RealmBlueprint): Int {
        // If chunk (0, 0) already has generated terrain, find real dry solid ground near (8, 8) (ignoring trees/leaves)
        val chunk = level.getChunk(0, 0)
        if (!chunk.sections.all { it.hasOnlyAir() }) {
            val minY = level.minBuildHeight + 4
            val maxY = level.maxBuildHeight - 10
            for (y in maxY downTo minY) {
                val pos = BlockPos(8, y, 8)
                val st = level.getBlockState(pos)
                if (st.isAir || !st.fluidState.isEmpty || st.`is`(BlockTags.LEAVES) || st.`is`(BlockTags.LOGS)) continue
                val surfaceY = (y + 1).coerceAtLeast(if (blueprint.seaLevel > -64) blueprint.seaLevel + 1 else minY)
                return surfaceY.coerceIn(level.minBuildHeight + 8, level.maxBuildHeight - 16)
            }
        }

        // Deferred first-entry genesis or Void realm: compute exact expected surface height at (8, 8)
        val sampledH = blueprint.heightMap?.sampleForChannel(8.0, 8.0, NoiseChannel.HEIGHT)?.toInt()
            ?: RealmBlueprint.DEFAULT_SEA_LEVEL
        val floorBaseline = if (blueprint.seaLevel <= -64) {
            sampledH
        } else {
            max(sampledH, blueprint.seaLevel)
        }
        return (floorBaseline + 1).coerceIn(level.minBuildHeight + 8, level.maxBuildHeight - 16)
    }

    fun directionToYaw(dir: Direction): Float = when (dir) {
        Direction.SOUTH -> 0f
        Direction.WEST -> 90f
        Direction.NORTH -> 180f
        Direction.EAST -> -90f
        else -> 0f
    }

    fun expandExistingRealm(
        server: MinecraftServer,
        sourceLevel: Level,
        sourcePos: BlockPos,
        dimId: ResourceLocation,
        oldRadius: Int,
        targetRadius: Int,
        blueprint: RealmBlueprint,
    ): Int {
        val dimService = IdeaWork.dimensionService()
        if (!dimService.isMounted(dimId)) {
            val mounted = dimService.mount(dimId)
            if (!mounted.isSuccess) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, mounted.message)
            }
        }
        val newRadius = targetRadius.coerceIn(oldRadius, 8)
        val dimColorPrimary = primaryAccentRgb(blueprint)
        val dimColorSecondary = secondaryAccentRgb(blueprint)
        FiniteRealmExpander.expandRealm(server, dimId, oldRadius, newRadius, blueprint, dimColorPrimary)

        val center = Vec3.atCenterOf(sourcePos).add(0.0, 1.5, 0.0)
        sourceLevel.playSound(null, sourcePos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.0f, 1.15f)
        playGenesisVfx(sourceLevel.dimension().location(), center, dimColorPrimary, dimColorSecondary)
        return newRadius
    }

    fun playGenesisVfx(
        dimId: ResourceLocation,
        center: Vec3,
        primaryRgb: Int,
        secondaryRgb: Int,
    ) {
        runCatching {
            val vfx = IdeaWork.vfxService()
            vfx.play(
                VfxCue.builder(BuiltinVfxPresets.GENESIS_RIFT, dimId, center)
                    .radius(7.5f)
                    .durationTicks(120)
                    .colorRgb(primaryRgb)
                    .build(),
            )
            vfx.play(
                VfxCue.builder(BuiltinVfxPresets.GENESIS_BLOOM, dimId, center)
                    .radius(9.0f)
                    .durationTicks(75)
                    .colorRgb(secondaryRgb)
                    .build(),
            )
        }
    }

    /**
     * Cross-dimension transfer for non-player [Entity] instances (items, mobs, animals, minecarts,
     * arrows, boats) modeled directly after vanilla Nether Portal transfer, safe on Fabric & Forge.
     */
    fun transferNonPlayerEntity(
        entity: Entity,
        targetLevel: ServerLevel,
        destX: Double,
        destY: Double,
        destZ: Double,
        destYaw: Float,
        nowTick: Long,
    ): Entity? {
        if (!entity.isAlive || !entity.canChangeDimensions()) return null
        if (entity.level() === targetLevel) {
            entity.moveTo(destX, destY, destZ, destYaw, entity.xRot)
            recordTeleportCooldown(entity.uuid, nowTick)
            return entity
        }
        entity.unRide()
        val created = entity.type.create(targetLevel) ?: return null
        created.restoreFrom(entity)
        created.moveTo(destX, destY, destZ, destYaw, entity.xRot)
        created.deltaMovement = entity.deltaMovement
        created.yHeadRot = destYaw
        created.setPortalCooldown()
        recordTeleportCooldown(created.uuid, nowTick)
        targetLevel.addDuringTeleport(created)
        entity.remove(Entity.RemovalReason.CHANGED_DIMENSION)
        return created
    }

    /**
     * Unified gate entry into [dimId] for BOTH [ServerPlayer] and any non-player [Entity].
     * Always resolves or constructs the paired Nether-style Return Gate in [dimId] first and
     * delivers the traveler directly onto the open front arrival pad facing outward.
     */
    fun teleportEntityIntoRealm(
        entity: Entity,
        sourceLevel: Level?,
        sourcePos: BlockPos,
        dimId: ResourceLocation,
        blueprint: RealmBlueprint,
        ownerUuid: UUID?,
        builtRadius: Int,
        onReturnGatePlaced: () -> Unit,
    ): Boolean {
        val server = entity.server ?: return false
        val now = server.tickCount.toLong()
        val isPlayer = entity is ServerPlayer
        if (!canTeleportNow(entity.uuid, now, isPlayer)) return false

        val dimService = IdeaWork.dimensionService()
        if (entity is ServerPlayer && !dimService.canEnter(dimId, entity.uuid, entity.hasPermissions(2))) {
            entity.displayClientMessage(
                Component.translatable("hexcasting.mishap.miehex_revolution.realm.access_denied", dimId.toString())
                    .withStyle(ChatFormatting.RED),
                true,
            )
            return false
        }

        if (!dimService.isMounted(dimId)) {
            val mounted = dimService.mount(dimId)
            if (!mounted.isSuccess) {
                Miehex_revolution.LOGGER.warn("Failed to mount realm {} for gate teleport: {}", dimId, mounted.message)
                return false
            }
        }

        val targetKey = ResourceKey.create(Registries.DIMENSION, dimId)
        val targetLevel = server.getLevel(targetKey)
        if (targetLevel == null) {
            Miehex_revolution.LOGGER.warn("Realm {} ServerLevel missing after mount during gate teleport", dimId)
            return false
        }

        val meta = IdeaRealmSavedData.get(server).get(dimId)
        val fallbackPad = meta?.let {
            RealmPalette.fromMeta(it.primaryRgb, it.secondaryRgb, it.seedItemId).surfaceBlock
        } ?: Blocks.STONE.defaultBlockState()
        val padState = resolveLandingPadBlock(blueprint, fallbackPad)

        val gateInfo = ensureRealmReturnGate(
            server = server,
            targetLevel = targetLevel,
            dimId = dimId,
            blueprint = blueprint,
            padState = padState,
            sourceDimId = sourceLevel?.dimension()?.location(),
            sourcePos = sourcePos,
            ownerUuid = ownerUuid,
            builtRadius = builtRadius.coerceAtLeast(0),
        )
        if (gateInfo != null) {
            onReturnGatePlaced()
        }

        // Arrival point IS the destination Return Gate portal itself (`gatePos.above()`),
        // locked via PORTAL_EXIT_LOCK until the traveler steps off the gate.
        val arrivalPos = gateInfo?.let { (gPos, _) -> gPos.above() }
            ?: BlockPos(8, chooseArrivalPadY(targetLevel, blueprint) + 1, 8)
        val arrivalYaw = gateInfo?.let { (_, gFacing) -> directionToYaw(gFacing) } ?: entity.yRot
        val destX = arrivalPos.x + 0.5
        val destY = arrivalPos.y.toDouble()
        val destZ = arrivalPos.z + 0.5
        val primaryRgb = primaryAccentRgb(blueprint)
        val secondaryRgb = secondaryAccentRgb(blueprint)

        if (entity is ServerPlayer) {
            entity.teleportTo(
                targetLevel,
                destX,
                destY,
                destZ,
                emptySet<RelativeMovement>(),
                arrivalYaw,
                entity.xRot,
            )
            if (entity.level().dimension() != targetKey) {
                Miehex_revolution.LOGGER.warn("Player {} failed to complete teleport into {}", entity.scoreboardName, dimId)
                return false
            }
            recordTeleportCooldown(entity.uuid, now)
            targetLevel.playSound(null, arrivalPos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.85f, 0.92f)
            targetLevel.playSound(null, arrivalPos, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 0.42f, 1.30f)
            MsgRealmTransitionS2C(primaryRgb, secondaryRgb, entering = true).sendToPlayer(entity)
            IdeaRealmRuntime.applyRealmTintIfInside(entity)
            IdeaRealmRuntime.syncRealmTimeIfInside(entity)
            IdeaRealmRuntime.maybeTriggerFirstEntryGenesis(server, targetLevel, entity, arrivalPos)
        } else {
            val moved = transferNonPlayerEntity(entity, targetLevel, destX, destY, destZ, arrivalYaw, now) ?: return false
            targetLevel.playSound(null, arrivalPos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 0.65f, 1.15f)
            // Keep entity cleanly inside destination
            moved.fallDistance = 0f
        }

        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, dimId, Vec3.atCenterOf(arrivalPos))
                    .radius(2.2f)
                    .durationTicks(36)
                    .colorRgb(primaryRgb)
                    .build(),
            )
        }
        return true
    }

    /**
     * Resolves the return arrival position directly ON TOP of the source World Keystone (`sourcePos.above()`,
     * standing inside its rift just like emerging from a vanilla Nether Portal), falling back to a safe
     * adjacent tile only if the space above the Keystone is obstructed.
     */
    fun findArrivalOnSourceGate(level: ServerLevel, sourcePos: BlockPos): Pair<BlockPos, Float> {
        val st = level.getBlockState(sourcePos)
        val facing = if (st.hasProperty(RealmKeystoneBlock.FACING)) st.getValue(RealmKeystoneBlock.FACING) else Direction.SOUTH
        val yaw = directionToYaw(facing)
        val onGateFeet = sourcePos.above()
        val onGateHead = sourcePos.above(2)
        val clearOnGate = level.getBlockState(onGateFeet).getCollisionShape(level, onGateFeet).isEmpty &&
            level.getBlockState(onGateFeet).fluidState.isEmpty &&
            level.getBlockState(onGateHead).getCollisionShape(level, onGateHead).isEmpty &&
            level.getBlockState(onGateHead).fluidState.isEmpty
        if (clearOnGate) {
            return onGateFeet to yaw
        }
        return RealmActionSupport.findSafeStandingNear(level, sourcePos) to yaw
    }
}
