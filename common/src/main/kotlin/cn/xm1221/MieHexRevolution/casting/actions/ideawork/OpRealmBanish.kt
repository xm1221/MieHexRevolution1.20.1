package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.compat.cinematics.KaitianCinematicCompat
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.noise.IdeaStemBuilder
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import cn.xm1221.ideawork.api.dimension.DimensionLifetime
import cn.xm1221.ideawork.api.dimension.DimensionPreset
import cn.xm1221.ideawork.api.dimension.DimensionSpec
import cn.xm1221.ideawork.api.dimension.EvacuationPolicy
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import net.minecraft.Util
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.RelativeMovement

/**
 * `[Entity, Num(durationTicks 40..1200)] -> []`
 * Domain-expansion style temporary banishment into an ephemeral void pocket realm that collapses
 * and evacuates occupants when the timer ends.
 */
class OpRealmBanish : SpellAction {
    override val argc: Int get() = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val target = args.getEntity(0, argc)
        if (target != env.castingEntity) {
            env.assertEntityInRange(target)
        }
        val duration = args.getIntBetween(1, 40, 1200, argc)
        val server = env.world.server
        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID

        RealmActionSupport.checkQuota(server, owner, ephemeral = true)
        val palette = RealmPalette.fromEnv(env)
        val cost = AbstractDraw.dustToMedia(15.0 + duration * 0.08)
        val originPos = target.position()

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val actualOwner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val dimId = IdeaRealmRuntime.nextRealmId(server, actualOwner, "banish")
                    val spec = DimensionSpec.builder(dimId)
                        .owner(actualOwner)
                        .access(AccessMode.PRIVATE)
                        .lifetime(DimensionLifetime.EPHEMERAL)
                        .preset(DimensionPreset.VOID)
                        .mountImmediately(true)
                        .customStemFactory { srv ->
                            IdeaStemBuilder.buildFiniteVoidStem(srv, palette.dimensionTypeId, palette.biomeKey)
                        }
                        .build()

                    val res = IdeaWork.dimensionService().create(spec)
                    if (!res.isSuccess) {
                        throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, res.message)
                    }

                    IdeaRealmSavedData.get(server).put(
                        IdeaRealmSavedData.RealmMeta(
                            dimId = dimId,
                            ownerUuid = actualOwner,
                            presetIndex = IdeaStemBuilder.PRESET_VOID,
                            ephemeral = true,
                            infinite = false,
                            primaryRgb = palette.primaryRgb,
                            secondaryRgb = palette.secondaryRgb,
                            skyTintStrength = 0.85,
                            seedItemId = palette.seedItemId,
                            dimensionTypeId = palette.dimensionTypeId,
                            blueprintTag = null,
                            worldSeed = server.overworld().seed xor dimId.hashCode().toLong(),
                            ephemeralExpireServerTick = server.tickCount.toLong() + duration + 40L,
                        ),
                    )

                    val targetLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimId))
                    var vfxCenter = BlockPos(8, 64, 8)
                    if (targetLevel != null) {
                        IdeaRealmRuntime.applyRealmWorldBorder(targetLevel, chunkRadius = 0, syncPlayers = false)
                        val landing = RealmActionSupport.findOrPrepareLanding(targetLevel, palette.surfaceBlock)
                        vfxCenter = landing
                        if (target is ServerPlayer) {
                            IdeaWork.dimensionService().allowPlayer(dimId, target.uuid)
                            target.teleportTo(
                                targetLevel,
                                landing.x + 0.5,
                                landing.y.toDouble(),
                                landing.z + 0.5,
                                emptySet<RelativeMovement>(),
                                target.yRot,
                                target.xRot,
                            )
                            IdeaRealmRuntime.applyRealmTintIfInside(target)
                            KaitianCinematicCompat.playVoidBanish(
                                player = target,
                                landingPos = landing,
                                durationTicks = duration,
                                primaryRgb = palette.primaryRgb,
                            )
                        } else {
                            target.teleportTo(
                                targetLevel,
                                landing.x + 0.5,
                                landing.y.toDouble(),
                                landing.z + 0.5,
                                emptySet<RelativeMovement>(),
                                target.yRot,
                                target.xRot,
                            )
                        }
                    }

                    val collapseTick = (duration - 25).coerceAtLeast(1)
                    val timeline = GenesisTimeline.builder(dimId, vfxCenter, server.overworld().seed)
                        .addVfxAt(0, BuiltinVfxPresets.GENESIS_RIFT, 6.0f, 35, colorRgb = palette.primaryRgb)
                        .addVfxAt(collapseTick, BuiltinVfxPresets.DIMENSIONAL_COLLAPSE, 10.0f, 25, colorRgb = palette.secondaryRgb)
                        .addCallbackAt(duration) { srv ->
                            IdeaWork.dimensionService().destroy(dimId, EvacuationPolicy.EVACUATE_TO_OVERWORLD)
                            IdeaRealmSavedData.get(srv).remove(dimId)
                        }
                        .build()
                    IdeaWork.timelineService().launch(timeline)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(originPos, 1.8, 24)),
        )
    }
}
