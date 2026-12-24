package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTransitionS2C
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import cn.xm1221.ideawork.api.dimension.DimensionLifetime
import cn.xm1221.ideawork.api.dimension.DimensionPreset
import cn.xm1221.ideawork.api.dimension.DimensionSpec
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.Vec3
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Marker interface for block entities that anchor a two-way spatial portal (Keystone & Astrolabe)
 * so return gates recognize both block types when returning from an Idea Realm.
 */
interface RealmGateAnchor

/**
 * Shared realm creation, ring expansion, VFX, and hardened gate teleportation helpers
 * used by [cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity].
 */
object RealmPortalSupport {
    private const val GATE_WALK_COOLDOWN_TICKS = 60L
    private const val GATE_CLICK_COOLDOWN_TICKS = 15L
    private val GLOBAL_TELEPORT_COOLDOWNS = ConcurrentHashMap<UUID, Long>()

    fun clearTeleportCooldowns() {
        GLOBAL_TELEPORT_COOLDOWNS.clear()
    }

    fun pruneStaleCooldowns(nowTick: Long) {
        GLOBAL_TELEPORT_COOLDOWNS.entries.removeIf { nowTick - it.value > 200L }
    }

    fun canTeleportNow(playerUuid: UUID, nowTick: Long, fromWalkIn: Boolean): Boolean {
        val minCooldown = if (fromWalkIn) GATE_WALK_COOLDOWN_TICKS else GATE_CLICK_COOLDOWN_TICKS
        val last = GLOBAL_TELEPORT_COOLDOWNS[playerUuid] ?: -999L
        return nowTick - last >= minCooldown
    }

    fun recordTeleportCooldown(playerUuid: UUID, nowTick: Long) {
        GLOBAL_TELEPORT_COOLDOWNS[playerUuid] = nowTick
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
        val skyKey = blueprint.skyPreset?.key
            ?: if (blueprint.isVoid) "twilight" else "day"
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
        val cfg = Miehex_revolutionServerConfig.config
        RealmActionSupport.checkQuota(server, actualOwner, ephemeral = false)

        val dimId = IdeaRealmRuntime.nextRealmId(server, actualOwner, idTag)
        val finalRadius = targetRadius.coerceIn(0, 8)
        // Defer terrain generation until the caster's first entry so they witness progressive genesis in real time!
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

        IdeaRealmSavedData.get(server).put(
            IdeaRealmSavedData.RealmMeta(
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
            ),
        )
        IdeaRealmRuntime.initializeRealmClock(dimId, initialTime, effectiveCycle)

        var returnGatePlaced = false
        val targetLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimId))
        if (targetLevel != null) {
            val padState = resolveLandingPadBlock(blueprint, palette.surfaceBlock)
            val landing = if (deferInitialTerrain) {
                prepareGenesisLandingDais(targetLevel, blueprint, padState)
            } else {
                RealmActionSupport.findOrPrepareLanding(targetLevel, padState)
            }
            val placed = RealmActionSupport.placeReturnGateNearLanding(
                targetLevel = targetLevel,
                landing = landing,
                padState = padState,
                sourceDimId = sourceLevel.dimension().location(),
                sourcePos = sourcePos,
                realmDimId = dimId,
                blueprint = blueprint,
                ownerUuid = actualOwner,
                builtRadius = finalRadius,
            )
            returnGatePlaced = placed != null
        }

        return GenesisOutcome(
            dimId = dimId,
            ownerUuid = actualOwner,
            builtRadius = finalRadius,
            returnGatePlaced = returnGatePlaced,
        )
    }

    /**
     * Builds a serene floating 3×3 genesis dais centered inside spawn chunk `(0, 0)` at `(8, baseY, 8)`
     * so the dais and adjacent return gate stay strictly inside chunk `(0, 0)` and never spill into
     * outer rings `(-1, 0)` / `(0, -1)` / `(-1, -1)`.
     */
    fun prepareGenesisLandingDais(
        level: net.minecraft.server.level.ServerLevel,
        blueprint: RealmBlueprint,
        padState: BlockState,
    ): BlockPos {
        val centerX = 8
        val centerZ = 8
        val sampledH = blueprint.heightMap?.sampleForChannel(
            centerX.toDouble(),
            centerZ.toDouble(),
            cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel.HEIGHT,
        )?.toInt()
            ?: RealmBlueprint.DEFAULT_SEA_LEVEL
        val floorBaseline = if (blueprint.seaLevel <= -64) {
            sampledH
        } else {
            kotlin.math.max(sampledH, blueprint.seaLevel)
        }
        val baseY = floorBaseline.coerceIn(level.minBuildHeight + 8, level.maxBuildHeight - 24)
        val safePad = if (padState.isAir) Blocks.STONE.defaultBlockState() else padState
        val trim = Blocks.POLISHED_DEEPSLATE.defaultBlockState()
        for (dx in -1..1) {
            for (dz in -1..1) {
                val p = BlockPos(centerX + dx, baseY, centerZ + dz)
                val block = if (kotlin.math.abs(dx) == 1 && kotlin.math.abs(dz) == 1) trim else safePad
                level.setBlockAndUpdate(p, block)
            }
        }
        return BlockPos(centerX, baseY + 1, centerZ)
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
        val cfg = Miehex_revolutionServerConfig.config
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
                    .durationTicks(100)
                    .colorRgb(primaryRgb)
                    .build(),
            )
            vfx.play(
                VfxCue.builder(BuiltinVfxPresets.GENESIS_BLOOM, dimId, center)
                    .radius(9.0f)
                    .durationTicks(70)
                    .colorRgb(secondaryRgb)
                    .build(),
            )
        }
    }

    /**
     * Hardened gate teleportation into [dimId], ensuring the destination is mounted, ACL-checked,
     * landed directly at the prepared landing pad (and paired return gate), and logged on any failure.
     */
    fun teleportIntoRealm(
        player: ServerPlayer,
        sourceLevel: Level?,
        sourcePos: BlockPos,
        dimId: ResourceLocation,
        blueprint: RealmBlueprint,
        ownerUuid: UUID?,
        builtRadius: Int,
        returnGatePlaced: Boolean,
        fromWalkIn: Boolean,
        onReturnGatePlaced: () -> Unit,
    ): Boolean {
        val server = player.server ?: return false
        val now = server.tickCount.toLong()
        if (!canTeleportNow(player.uuid, now, fromWalkIn)) return false

        val dimService = IdeaWork.dimensionService()
        if (!dimService.canEnter(dimId, player.uuid, player.hasPermissions(2))) {
            player.displayClientMessage(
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
        val landing = RealmActionSupport.findOrPrepareLanding(targetLevel, padState)

        player.teleportTo(
            targetLevel,
            landing.x + 0.5,
            landing.y.toDouble(),
            landing.z + 0.5,
            emptySet<RelativeMovement>(),
            player.yRot,
            player.xRot,
        )
        if (player.level().dimension() != targetKey) {
            Miehex_revolution.LOGGER.warn("Player {} failed to complete teleport into {}", player.scoreboardName, dimId)
            return false
        }

        recordTeleportCooldown(player.uuid, now)
        val primaryRgb = primaryAccentRgb(blueprint)
        val secondaryRgb = secondaryAccentRgb(blueprint)
        targetLevel.playSound(null, landing, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.85f, 0.92f)
        targetLevel.playSound(null, landing, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 0.42f, 1.35f)
        MsgRealmTransitionS2C(primaryRgb, secondaryRgb, entering = true).sendToPlayer(player)

        if (!returnGatePlaced) {
            val sourceDimId = sourceLevel?.dimension()?.location()
            if (sourceDimId != null) {
                val placed = RealmActionSupport.placeReturnGateNearLanding(
                    targetLevel = targetLevel,
                    landing = landing,
                    padState = padState,
                    sourceDimId = sourceDimId,
                    sourcePos = sourcePos,
                    realmDimId = dimId,
                    blueprint = blueprint,
                    ownerUuid = ownerUuid,
                    builtRadius = builtRadius.coerceAtLeast(0),
                )
                if (placed != null) {
                    onReturnGatePlaced()
                }
            }
        }

        IdeaRealmRuntime.applyRealmTintIfInside(player)
        IdeaRealmRuntime.syncRealmTimeIfInside(player)
        IdeaRealmRuntime.maybeTriggerFirstEntryGenesis(server, targetLevel, player, landing)
        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, dimId, Vec3.atCenterOf(landing))
                    .radius(2.2f)
                    .durationTicks(18)
                    .colorRgb(primaryRgb)
                    .build(),
            )
        }
        return true
    }
}
