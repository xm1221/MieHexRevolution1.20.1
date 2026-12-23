package cn.xm1221.MieHexRevolution.ideawork

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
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
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.Vec3

/**
 * Runtime hooks linking IdeaWork dimension lifecycle with MieHexRevolution pigment sky tints,
 * persistent infinite-realm restoration, and ephemeral realm auto-expiration.
 */
object IdeaRealmRuntime {
    private const val TINT_REFRESH_INTERVAL = 160
    private const val TINT_DURATION_TICKS = 400
    private const val EXPIRY_CHECK_INTERVAL = 20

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
        }

        PlayerEvent.CHANGE_DIMENSION.register { player, _, _ ->
            applyRealmTintIfInside(player)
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
            // Ephemeral dimensions are cleaned up by IdeaWork; prune their saved metadata too.
            val data = IdeaRealmSavedData.get(server)
            for (meta in data.all()) {
                if (meta.ephemeral) {
                    data.remove(meta.dimId)
                }
            }
        }
    }

    fun maybeTriggerFirstEntryGenesis(
        server: MinecraftServer,
        level: net.minecraft.server.level.ServerLevel,
        player: ServerPlayer,
        landingPos: net.minecraft.core.BlockPos,
    ) {
        val dimId = level.dimension().location()
        val saved = IdeaRealmSavedData.get(server)
        val meta = saved.get(dimId) ?: return
        if (meta.initialGenesisCompleted) return

        saved.put(meta.copy(initialGenesisCompleted = true))
        val bp = meta.blueprintTag?.let { cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint.fromTag(it) }
            ?: cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint(voidMode = true)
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

    fun sendRealmSkyTint(player: ServerPlayer, meta: IdeaRealmSavedData.RealmMeta) {
        if (meta.skyTintStrength <= 0.001) return
        MsgSkyTintS2C(
            dimension = meta.dimId,
            center = player.position(),
            radius = 256.0,
            color = rgbToVec3(meta.primaryRgb),
            durationTicks = TINT_DURATION_TICKS,
            strength = meta.skyTintStrength,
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
        if (tick % TINT_REFRESH_INTERVAL == 0) {
            val saved = IdeaRealmSavedData.get(server)
            for (player in server.playerList.players) {
                val meta = saved.get(player.level().dimension().location()) ?: continue
                sendRealmSkyTint(player, meta)
            }
        }
        if (tick % EXPIRY_CHECK_INTERVAL == 0 && IdeaWork.isInitialized()) {
            val saved = IdeaRealmSavedData.get(server)
            val dimService = IdeaWork.dimensionService()
            val vfxService = IdeaWork.vfxService()
            for (meta in saved.all()) {
                if (meta.ephemeral && meta.ephemeralExpireServerTick > 0L && tick >= meta.ephemeralExpireServerTick) {
                    runCatching {
                        vfxService.play(
                            VfxCue.builder(
                                BuiltinVfxPresets.DIMENSIONAL_COLLAPSE,
                                meta.dimId,
                                Vec3(0.0, cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint.DEFAULT_SEA_LEVEL.toDouble(), 0.0),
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
