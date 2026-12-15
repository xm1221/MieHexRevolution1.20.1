package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.DimensionLifetime
import net.minecraft.Util

/**
 * `[] -> [RealmIota | Null]`
 * Reflection returning a [RealmIota] if the caster is currently in an IdeaWork-managed realm.
 */
class OpRealmCurrent : ConstMediaAction {
    override val argc: Int get() = 0

    override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
        val dimId = env.world.dimension().location()
        if (dimId.namespace != IdeaWork.MOD_ID) {
            return listOf(NullIota())
        }
        val meta = IdeaRealmSavedData.get(env.world.server).get(dimId)
        val handle = IdeaWork.dimensionService().find(dimId)
        if (meta == null && handle == null) {
            return listOf(NullIota())
        }
        val iota = RealmIota(
            RealmIota.Data(
                dimId = dimId,
                presetIndex = meta?.presetIndex ?: 0,
                ephemeral = meta?.ephemeral ?: (handle?.lifetime == DimensionLifetime.EPHEMERAL),
                ownerUuid = meta?.ownerUuid ?: handle?.owner ?: Util.NIL_UUID,
                colorRgb = meta?.primaryRgb ?: RealmIota.DEFAULT_COLOR,
                infinite = meta?.infinite ?: false,
            ),
        )
        return listOf(iota)
    }
}
