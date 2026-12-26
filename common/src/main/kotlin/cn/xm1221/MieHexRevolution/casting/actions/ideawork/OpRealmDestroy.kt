package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealm
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.compat.cinematics.KaitianCinematicCompat
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.EvacuationPolicy
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.GenesisTimeline
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceKey
import net.minecraft.world.phys.Vec3

/**
 * `[RealmIota] -> []`
 * Triggers dimensional collapse VFX and destroys the target Idea Realm, evacuating players.
 */
class OpRealmDestroy : SpellAction {
    override val argc: Int get() = 1

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val realm = args.getRealm(0, argc)
        val dimId = realm.data.dimId
        val dimService = IdeaWork.dimensionService()
        val handle = dimService.find(dimId)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND, dimId.toString())
        RealmActionSupport.checkOwnerOrOp(env, handle.owner ?: realm.data.ownerUuid)

        val center = env.castingEntity?.position() ?: Vec3.atCenterOf(env.world.sharedSpawnPos)
        val cost = AbstractDraw.dustToMedia(2.0)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val server = env.world.server
                    val color = IdeaRealmSavedData.get(server).get(dimId)?.primaryRgb ?: realm.data.colorRgb
                    val collapsePos = BlockPos(8, 64, 8)
                    val cinematicViewers = server.getLevel(ResourceKey.create(Registries.DIMENSION, dimId))?.let { realmLevel ->
                        KaitianCinematicCompat.playRealmCollapse(realmLevel, collapsePos, color)
                    } ?: 0
                    val vfxTicks = if (cinematicViewers > 0) 70 else 55
                    val destroyTick = if (cinematicViewers > 0) 64 else 45
                    val timeline = GenesisTimeline.builder(dimId, collapsePos, server.overworld().seed)
                        .addVfxAt(0, BuiltinVfxPresets.DIMENSIONAL_COLLAPSE, 12.0f, vfxTicks, colorRgb = color)
                        .addCallbackAt(destroyTick) { srv ->
                            IdeaWork.dimensionService().destroy(dimId, EvacuationPolicy.EVACUATE_TO_OVERWORLD)
                            IdeaRealmSavedData.get(srv).remove(dimId)
                            cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime.clearRealmClock(dimId)
                        }
                        .build()
                    IdeaWork.timelineService().launch(timeline)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(center, 1.5, 20)),
        )
    }
}
