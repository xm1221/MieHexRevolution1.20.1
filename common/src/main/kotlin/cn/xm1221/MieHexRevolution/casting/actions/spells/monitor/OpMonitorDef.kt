package cn.xm1221.MieHexRevolution.casting.actions.spells.monitor

import at.petrak.hexcasting.api.casting.asActionResult
import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.iota.EntityIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.util.HexMonitorRecords

class OpMonitorDef : ConstMediaAction {
    override val argc: Int
        get() = 1

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): List<Iota> {
        val target = args.getEntity(env.world, 0, argc)
        if (!Miehex_revolution.isMonitorEntity(target.type)) {
            throw MishapInvalidIota.of(EntityIota(target), 0, "monitor")
        }
        val res = mutableListOf<Iota>()
        for ((caster, cam) in HexMonitorRecords.CAMERAS) {
            if (cam == target && !caster.hasDisconnected()) {
                res.add(EntityIota(caster))
            }
        }
        return res.asActionResult
    }
}
