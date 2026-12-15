package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getBool
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoise
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import cn.xm1221.ideawork.api.dimension.DimensionLifetime
import cn.xm1221.ideawork.api.dimension.DimensionPreset
import cn.xm1221.ideawork.api.dimension.DimensionSpec
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import net.minecraft.Util
import net.minecraft.world.phys.Vec3

/**
 * Great Spell: `[NoiseIota, Bool(ephemeral)] -> [RealmIota]`
 * Creates an infinite mathematical dimension driven by a stateless [NoiseExpr] DensityFunction.
 */
class OpRealmCreateNoise : SpellAction {
    override val argc: Int get() = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val cfg = Miehex_revolutionServerConfig.config
        if (!cfg.enableInfiniteNoiseRealms) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.INFINITE_DISABLED)
        }
        val noise = args.getNoise(0, argc)
        val ephemeral = args.getBool(1, argc)
        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
        val server = env.world.server

        RealmActionSupport.checkQuota(server, owner, ephemeral)
        val palette = RealmPalette.fromEnv(env)
        val nodes = noise.expr.nodeCount.toDouble()
        val baseDust = (if (ephemeral) 50.0 else 250.0) + nodes * nodes * 0.5
        val cost = AbstractDraw.dustToMedia(baseDust * palette.richnessMultiplier)
        val center = env.castingEntity?.position() ?: Vec3.atCenterOf(env.world.sharedSpawnPos)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val actualOwner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val dimId = IdeaRealmRuntime.nextRealmId(server, actualOwner, if (ephemeral) "n_eph" else "n_inf")
                    val lifetime = if (ephemeral) DimensionLifetime.EPHEMERAL else DimensionLifetime.PERSISTENT

                    val spec = DimensionSpec.builder(dimId)
                        .owner(actualOwner)
                        .access(AccessMode.PRIVATE)
                        .lifetime(lifetime)
                        .preset(DimensionPreset.VOID)
                        .mountImmediately(true)
                        .customStemFactory { srv ->
                            IdeaStemBuilder.buildInfiniteNoiseStem(srv, palette, noise.expr)
                        }
                        .build()

                    val res = IdeaWork.dimensionService().create(spec)
                    if (!res.isSuccess) {
                        throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, res.message)
                    }

                    val expireTick = if (ephemeral) {
                        server.tickCount.toLong() + cfg.defaultEphemeralLifetimeTicks.coerceAtLeast(100)
                    } else {
                        -1L
                    }
                    IdeaRealmSavedData.get(server).put(
                        IdeaRealmSavedData.RealmMeta(
                            dimId = dimId,
                            ownerUuid = actualOwner,
                            presetIndex = -1,
                            ephemeral = ephemeral,
                            infinite = true,
                            primaryRgb = palette.primaryRgb,
                            secondaryRgb = palette.secondaryRgb,
                            skyTintStrength = 0.78,
                            seedItemId = palette.seedItemId,
                            dimensionTypeId = palette.dimensionTypeId,
                            noiseExprTag = noise.expr.toTag(),
                            worldSeed = server.overworld().seed xor dimId.hashCode().toLong(),
                            ephemeralExpireServerTick = expireTick,
                        ),
                    )

                    runCatching {
                        val vfx = IdeaWork.vfxService()
                        vfx.play(
                            VfxCue.builder(BuiltinVfxPresets.GENESIS_RIFT, env.world.dimension().location(), center)
                                .radius(5.0f)
                                .durationTicks(60)
                                .colorRgb(palette.primaryRgb)
                                .build(),
                        )
                        vfx.play(
                            VfxCue.builder(BuiltinVfxPresets.GENESIS_BLOOM, env.world.dimension().location(), center)
                                .radius(4.0f)
                                .durationTicks(45)
                                .colorRgb(palette.secondaryRgb)
                                .build(),
                        )
                    }

                    val iota = RealmIota(
                        RealmIota.Data(
                            dimId = dimId,
                            presetIndex = -1,
                            ephemeral = ephemeral,
                            ownerUuid = actualOwner,
                            colorRgb = palette.primaryRgb,
                            infinite = true,
                        ),
                    )
                    return image.copy(stack = image.stack + iota)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(center, 2.5, 32)),
        )
    }
}
