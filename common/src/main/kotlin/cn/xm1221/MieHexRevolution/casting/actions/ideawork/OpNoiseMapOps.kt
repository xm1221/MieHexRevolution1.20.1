package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBool
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMapLimitException
import kotlin.math.roundToLong

object OpNoiseMapOps {
    private val COST_LOW = (MediaConstants.DUST_UNIT * 0.05).toLong()
    private val COST_STAMP = (MediaConstants.DUST_UNIT * 0.1).toLong()

    /** `[Num(seed), Num(min), Num(max)] -> [NoiseMap]` */
    object Create : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val seed = args.getDouble(0, argc).roundToLong()
            val minVal = args.getDouble(1, argc)
            val maxVal = args.getDouble(2, argc)
            return listOf(NoiseMapIota(NoiseMap.create(seed, minVal, maxVal)))
        }
    }

    /** `[NoiseMap, Num(wavelength)] -> [NoiseMap]` */
    object Scale : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val map = args.getNoiseMap(0, argc).map
            val wl = args.getDouble(1, argc)
            if (!wl.isFinite() || wl <= 0.0) {
                throw MishapInvalidIota.of(args[1], argc - 2, "double.positive")
            }
            return listOf(NoiseMapIota(map.withWavelength(wl)))
        }
    }

    /** `[NoiseMap, Vec(x,_,z), Num(radius), Num(val), Bool(isAdd)] -> [NoiseMap]` */
    object Stamp : ConstMediaAction {
        override val argc: Int get() = 5
        override val mediaCost: Long get() = COST_STAMP

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val map = args.getNoiseMap(0, argc).map
            val pos = args.getVec3(1, argc)
            val radius = args.getDouble(2, argc)
            if (!radius.isFinite() || radius <= 0.0) {
                throw MishapInvalidIota.of(args[2], argc - 3, "double.positive")
            }
            val value = args.getDouble(3, argc)
            val isAdd = args.getBool(4, argc)
            return try {
                listOf(NoiseMapIota(map.withStamp(pos.x, pos.z, radius, value, isAdd)))
            } catch (_: NoiseMapLimitException) {
                throw MishapRealmOperation(
                    MishapRealmOperation.Reason.NOISE_TOO_COMPLEX,
                    "${NoiseMap.MAX_STAMPS}",
                )
            }
        }
    }
}
