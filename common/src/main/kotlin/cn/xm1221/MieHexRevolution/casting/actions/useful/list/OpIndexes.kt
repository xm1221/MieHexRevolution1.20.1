package cn.xm1221.MieHexRevolution.casting.actions.useful.list

import at.petrak.hexcasting.api.casting.asActionResult
import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota

class OpIndexes : ConstMediaAction {
    override val argc: Int
        get() = 2

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): List<Iota> {
        val list = args.getList(0, argc)
        val iota = args[1]
        val res = mutableListOf<Iota>()
        for ((index, e) in list.withIndex()) {
            if (Iota.tolerates(e, iota)) {
                res.add(DoubleIota(index.toDouble()))
            }
        }
        return res.asActionResult
    }
}
