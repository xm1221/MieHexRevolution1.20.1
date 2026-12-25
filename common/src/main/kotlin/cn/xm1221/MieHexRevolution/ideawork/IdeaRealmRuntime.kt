package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTimeS2C
import cn.xm1221.MieHexRevolution.networking.msg.MsgSkyTintS2C
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.CustomStemResolver
import cn.xm1221.ideawork.api.dimension.CustomStemResolverRegistry
import cn.xm1221.ideawork.api.dimension.EvacuationPolicy
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import dev.architectury.event.events.common.LifecycleEvent
import dev.architectury.event.events.common.PlayerEvent
import dev.architectury.event.events.common.TickEvent
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.GameRules
import net.minecraft.world.phys.Vec3
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToLong

/**
 * Runtime hooks linking IdeaWork dimension lifecycle with MieHexRevolution pigment sky tints,
 * independent per-realm day-night cycles, persistent realm restoration, and ephemeral expiry.
 */
object IdeaRealmRuntime {
    private const val TINT_REFRESH_INTERVAL = 120
    private const val TIME_SYNC_INTERVAL = 40
    private const val ACTIVE_TIME_SAVE_INTERVAL = 1200
    private const val IDLE_TIME_SAVE_INTERVAL = 6000
    private const val TINT_DURATION_TICKS = 400
    private const val EXPIRY_CHECK_INTERVAL = 20

    private val realmDayTimes = ConcurrentHashMap<ResourceLocation, Double>()
    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true

        CustomStemResolverRegistry.register(
            Miehex_revolution.id("idea_realms"),
            CustomStemResolver { server, dimId -> IdeaStemBuilder.resolveForRestart(server, dimId) },
        )

        PlayerEvent.PLAYER_JOIN.register { player ->
            applyRealmTintIfInside(player)
            syncRealmTimeIfInside(player)
        }

        PlayerEvent.CHANGE_DIMENSION.register { player, _, _ ->
            applyRealmTintIfInside(player)
            syncRealmTimeIfInside(player)
            val srv = player.server
            if (srv != null) {
                maybeTriggerFirstEntryGenesis(srv, player.serverLevel(), player, player.blockPosition())
            }
        }

        TickEvent.SERVER_POST.register { server ->
            onServerTick(server)
        }

        LifecycleEvent.SERVER_STOPPING.register { server ->
            FiniteRealmExpander.clear()
            RealmKeystoneBlockEntity.clearTeleportCooldowns()
            val data = IdeaRealmSavedData.get(server)
            for (meta in data.all()) {
                if (meta.ephemeral) {
                    data.remove(meta.dimId)
                } else {
                    realmDayTimes[meta.dimId]?.let { t ->
                        data.put(meta.copy(currentDayTime = t.roundToLong()))
                    }
                }
            }
            realmDayTimes.clear()
        }
    }

    /** Returns the tracked independent dayTime for a cycling Idea Realm on the server, or null for vanilla/fixed dims. */
    fun getTrackedServerDayTime(dimId: ResourceLocation): Long? =
        realmDayTimes[dimId]?.roundToLong()

    /**
     * Returns the effective day-night cycle period in ticks for [level]:
     * - Fixed-time dimensions (Nether, End, frozen Idea Realms) return `0L`.
     * - Cycling Idea Realms return their configured `dayCycleTicks`.
     * - Vanilla Overworld / other cycling dimensions return `24000L`.
     */
    fun getDayCycleTicks(level: ServerLevel): Long {
        if (level.dimensionType().hasFixedTime()) return 0L
        val dimId = level.dimension().location()
        val meta = IdeaRealmSavedData.get(level.server).get(dimId)
        if (meta != null) {
            return meta.dayCycleTicks.coerceAtLeast(0L)
        }
        return RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
    }

    fun initializeRealmClock(dimId: ResourceLocation, initialDayTime: Long, dayCycleTicks: Long) {
        if (dayCycleTicks > 0L) {
            realmDayTimes[dimId] = initialDayTime.toDouble()
        } else {
            realmDayTimes.remove(dimId)
        }
    }

    fun clearRealmClock(dimId: ResourceLocation) {
        realmDayTimes.remove(dimId)
    }

    fun maybeTriggerFirstEntryGenesis(
        server: MinecraftServer,
        level: ServerLevel,
        player: ServerPlayer,
        landingPos: net.minecraft.core.BlockPos,
    ) {
        val dimId = level.dimension().location()
        val saved = IdeaRealmSavedData.get(server)
        val meta = saved.get(dimId) ?: return
        if (meta.initialGenesisCompleted) return

        saved.put(meta.copy(initialGenesisCompleted = true))
        val bp = meta.blueprintTag?.let { RealmBlueprint.fromTag(it) }
            ?: RealmBlueprint(voidMode = true)
        FiniteRealmExpander.startFirstEntryGenesis(
            server = server,
            dimId = dimId,
            targetRadius = meta.chunkRadius,
            blueprint = bp,
            primaryRgb = meta.primaryRgb,
            secondaryRgb = meta.secondaryRgb,
            landingPos = landingPos,
            worldSeed = meta.worldSeed,
        )
    }

    fun applyRealmTintIfInside(player: ServerPlayer) {
        val server = player.server ?: return
        val dimId = player.level().dimension().location()
        val meta = IdeaRealmSavedData.get(server).get(dimId) ?: return
        sendRealmSkyTint(player, meta)
    }

    fun syncRealmTimeIfInside(player: ServerPlayer) {
        val server = player.server ?: return
        val level = player.serverLevel()
        val dimId = level.dimension().location()
        val meta = IdeaRealmSavedData.get(server).get(dimId) ?: return
        if (meta.dayCycleTicks <= 0L || level.dimensionType().hasFixedTime()) return
        val curTime = realmDayTimes.computeIfAbsent(dimId) { meta.currentDayTime.toDouble() }
        MsgRealmTimeS2C(dimId, meta.dayCycleTicks, curTime).sendToPlayer(player)
    }

    fun sendRealmSkyTint(player: ServerPlayer, meta: IdeaRealmSavedData.RealmMeta) {
        if (meta.skyTintStrength <= 0.001) return
        val palette = meta.skyColors.ifEmpty {
            meta.blueprintTag?.let { RealmBlueprint.fromTag(it)?.effectiveSkyColors() }.orEmpty()
        }
        val primaryRgb = palette.firstOrNull() ?: meta.primaryRgb
        MsgSkyTintS2C(
            dimension = meta.dimId,
            center = player.position(),
            radius = 1024.0,
            color = rgbToVec3(primaryRgb),
            durationTicks = TINT_DURATION_TICKS,
            strength = meta.skyTintStrength,
            paletteColors = palette,
        ).sendToPlayer(player)
    }

    fun rgbToVec3(rgb: Int): Vec3 = Vec3(
        ((rgb ushr 16) and 0xFF) / 255.0,
        ((rgb ushr 8) and 0xFF) / 255.0,
        (rgb and 0xFF) / 255.0,
    )

    private fun onServerTick(server: MinecraftServer) {
        FiniteRealmExpander.tick(server)
        val tick = server.tickCount
        val saved = IdeaRealmSavedData.get(server)
        val doDaylight = server.gameRules.getBoolean(GameRules.RULE_DAYLIGHT)

        // Advance independent day-night clocks for live cycling Idea Realms
        if (doDaylight) {
            for (meta in saved.all()) {
                if (meta.dayCycleTicks <= 0L) continue
                val levelKey = ResourceKey.create(Registries.DIMENSION, meta.dimId)
                val lvl = server.getLevel(levelKey) ?: continue
                if (lvl.dimensionType().hasFixedTime()) continue
                val prev = realmDayTimes.computeIfAbsent(meta.dimId) { meta.currentDayTime.toDouble() }
                val next = prev + (24000.0 / meta.dayCycleTicks.toDouble())
                realmDayTimes[meta.dimId] = next
                val hasPlayers = lvl.players().isNotEmpty()
                val shouldSave = (hasPlayers && tick % ACTIVE_TIME_SAVE_INTERVAL == 0) ||
                    (tick % IDLE_TIME_SAVE_INTERVAL == 0)
                if (shouldSave) {
                    val rounded = next.roundToLong()
                    if (rounded != meta.currentDayTime) {
                        saved.put(meta.copy(currentDayTime = rounded))
                    }
                }
            }
        }

        if (tick % TIME_SYNC_INTERVAL == 0) {
            for (player in server.playerList.players) {
                syncRealmTimeIfInside(player)
            }
        }

        if (tick % TINT_REFRESH_INTERVAL == 0) {
            for (player in server.playerList.players) {
                val meta = saved.get(player.level().dimension().location()) ?: continue
                sendRealmSkyTint(player, meta)
            }
        }

        if (tick % EXPIRY_CHECK_INTERVAL == 0 && IdeaWork.isInitialized()) {
            val dimService = IdeaWork.dimensionService()
            val vfxService = IdeaWork.vfxService()
            for (meta in saved.all()) {
                if (meta.ephemeral && meta.ephemeralExpireServerTick > 0L && tick >= meta.ephemeralExpireServerTick) {
                    runCatching {
                        vfxService.play(
                            VfxCue.builder(
                                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE,
                                meta.dimId,
                                Vec3(0.0, RealmBlueprint.DEFAULT_SEA_LEVEL.toDouble(), 0.0),
                            )
                                .radius(12.0f)
                                .durationTicks(30)
                                .colorRgb(meta.primaryRgb)
                                .build(),
                        )
                    }
                    val res = dimService.destroy(meta.dimId, EvacuationPolicy.EVACUATE_TO_OVERWORLD)
                    if (res.isSuccess || !dimService.isMounted(meta.dimId)) {
                        saved.remove(meta.dimId)
                        realmDayTimes.remove(meta.dimId)
                    }
                }
            }
        }
    }

    fun nextRealmId(server: MinecraftServer, owner: java.util.UUID, tag: String): ResourceLocation {
        val seq = IdeaRealmSavedData.get(server).allocateSequence()
        val shortOwner = owner.toString().substring(0, 8)
        return ResourceLocation(IdeaWork.MOD_ID, "hex_${shortOwner}_${tag}_$seq")
    }
}
