package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBool
import at.petrak.hexcasting.api.casting.getPlayer
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealm
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import net.minecraft.world.phys.Vec3

/**
 * `[RealmIota, Entity(Player) | Null, Bool(allow)] -> []`
 * Updates per-player ACL trust or toggles PUBLIC/PRIVATE access mode on an owned Idea Realm.
 */
class OpRealmContract : SpellAction {
    override val argc: Int get() = 3

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val realm = args.getRealm(0, argc)
        val dimId = realm.data.dimId
        val targetPlayer = if (args[1] is NullIota) null else args.getPlayer(1, argc)
        val allow = args.getBool(2, argc)

        val dimService = IdeaWork.dimensionService()
        val handle = dimService.find(dimId)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND, dimId.toString())
        RealmActionSupport.checkOwnerOrOp(env, handle.owner ?: realm.data.ownerUuid)

        val center = env.castingEntity?.position() ?: Vec3.atCenterOf(env.world.sharedSpawnPos)
        val cost = AbstractDraw.dustToMedia(0.5)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val res = if (targetPlayer == null) {
                        val mode = if (allow) AccessMode.PUBLIC else AccessMode.PRIVATE
                        dimService.setAccess(dimId, mode)
                    } else if (allow) {
                        dimService.allowPlayer(dimId, targetPlayer.uuid)
                    } else {
                        dimService.denyPlayer(dimId, targetPlayer.uuid)
                    }
                    if (!res.isSuccess && res.status != cn.xm1221.ideawork.api.dimension.DimensionOperationStatus.UNCHANGED) {
                        throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, res.message)
                    }
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(center, 1.0, 12)),
        )
    }
}
