package cn.xm1221.MieHexRevolution.casting.actions.spells.monitor

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapOthersName
import cn.xm1221.MieHexRevolution.util.HexMonitorRecords
import net.minecraft.server.level.ServerPlayer

class OpMonitorGet : ConstMediaAction {
    override val argc: Int
        get() = 1

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): List<Iota> {
        val target = args.getEntity(0, argc)
        if (target !is ServerPlayer) {
            throw MishapInvalidIota.of(EntityIota(target), 0, "player")
        }
        val cam = HexMonitorRecords.CAMERAS[target]
        if (cam == null || cam == target || !cam.isAlive || cam.isRemoved) {
            if (cam != null) {
                HexMonitorRecords.clearPlayer(target)
            }
            throw MishapOthersName(target)
        }
        if (cam is ServerPlayer && cam != env.castingEntity) {
            throw MishapOthersName(cam)
        }
        return listOf(EntityIota(cam))
    }
}