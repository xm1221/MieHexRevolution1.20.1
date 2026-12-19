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
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealmBlueprint
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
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
 * Great Spell: `[RealmBlueprint, Bool(ephemeral)] -> [RealmIota]`
 * Assembles and mounts a custom infinite (or void fallback) dimension from a 6-channel [RealmBlueprint].
 */
class OpRealmCreateBlueprint : SpellAction {
    override val argc: Int get() = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val cfg = Miehex_revolutionServerConfig.config
        val bp = args.getRealmBlueprint(0, argc).blueprint
        val isInfiniteWorld = !bp.isVoid
        if (isInfiniteWorld && !cfg.enableInfiniteNoiseRealms) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.INFINITE_DISABLED)
        }
        val ephemeral = args.getBool(1, argc)
        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
        val server = env.world.server

        RealmActionSupport.checkQuota(server, owner, ephemeral)
        val palette = RealmPalette.fromPigmentOnly(env)
        val biomeDust = bp.biomes.size * 25.0 +
            bp.biomes.count { it.spirit.mode != BiomeSpiritMode.EXISTING } * 15.0
        val baseDust = if (bp.isVoid) {
            (if (ephemeral) 50.0 else 250.0) + biomeDust
        } else {
            (if (ephemeral) 80.0 else 350.0) + bp.mountedCount() * 15.0 + bp.totalStamps() * 4.0 + biomeDust
        }
        val cost = AbstractDraw.dustToMedia(baseDust)
        val center = env.castingEntity?.position() ?: Vec3.atCenterOf(env.world.sharedSpawnPos)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val actualOwner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val dimId = IdeaRealmRuntime.nextRealmId(
                        server,
                        actualOwner,
                        if (ephemeral) "bp_eph" else "bp_inf",
                    )
                    val lifetime = if (ephemeral) DimensionLifetime.EPHEMERAL else DimensionLifetime.PERSISTENT

                    val spec = DimensionSpec.builder(dimId)
                        .owner(actualOwner)
                        .access(AccessMode.PRIVATE)
                        .lifetime(lifetime)
                        .preset(DimensionPreset.VOID)
                        .mountImmediately(true)
                        .customStemFactory { srv ->
                            IdeaStemBuilder.buildBlueprintStem(srv, palette, bp)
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
                    val dimTypeId = bp.skyPreset?.dimensionTypeId
                        ?: if (bp.isVoid) RealmPalette.DIM_TYPE_TWILIGHT else RealmPalette.DIM_TYPE_DAY
                    val skyPresetKey = bp.skyPreset?.key
                        ?: if (bp.isVoid) "twilight" else "day"
                    // Preserve custom biome sky colors when Biome Spirits are sealed into the blueprint.
                    val effectiveSkyTintStrength = if (bp.biomes.isNotEmpty()) 0.0 else 0.78
                    val biomeAccents = bp.biomes.take(RealmIota.Data.MAX_ACCENT_COLORS).map { entry ->
                        val c = entry.spirit.resolveDisplayColors()
                        c.surfaceRgb
                    }
                    val realmDisplayColor = bp.biomes.firstOrNull()?.spirit?.resolveDisplayColors()?.skyRgb
                        ?: palette.primaryRgb
                    IdeaRealmSavedData.get(server).put(
                        IdeaRealmSavedData.RealmMeta(
                            dimId = dimId,
                            ownerUuid = actualOwner,
                            presetIndex = if (bp.isVoid) IdeaStemBuilder.PRESET_VOID else -1,
                            ephemeral = ephemeral,
                            infinite = isInfiniteWorld,
                            primaryRgb = palette.primaryRgb,
                            secondaryRgb = palette.secondaryRgb,
                            skyTintStrength = effectiveSkyTintStrength,
                            seedItemId = null,
                            dimensionTypeId = dimTypeId,
                            blueprintTag = bp.toTag(),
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
                            presetIndex = if (bp.isVoid) IdeaStemBuilder.PRESET_VOID else -1,
                            ephemeral = ephemeral,
                            ownerUuid = actualOwner,
                            colorRgb = realmDisplayColor,
                            infinite = isInfiniteWorld,
                            skyPresetKey = skyPresetKey,
                            biomeCount = bp.biomes.size,
                            accentColors = biomeAccents,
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
