package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getLong
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoise
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseExpr
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseTooComplexException

/**
 * Stack algebra actions constructing and combining immutable [NoiseIota] expression trees.
 */
object OpNoiseAlgebra {

    private inline fun wrap(block: () -> NoiseExpr): List<Iota> {
        val expr = try {
            block()
        } catch (e: NoiseTooComplexException) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.NOISE_TOO_COMPLEX, e.message ?: "")
        }
        return listOf(NoiseIota(expr))
    }

    object Const : ConstMediaAction {
        override val argc: Int get() = 1
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 100
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.constant(args.getDouble(0, argc)) }
    }

    object YGrad : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 100
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.yGradient(args.getDouble(0, argc), args.getDouble(1, argc)) }
    }

    object Simplex2D : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.simplex2D(args.getLong(0, argc), args.getDouble(1, argc)) }
    }

    object Simplex3D : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 40
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.simplex3D(args.getLong(0, argc), args.getDouble(1, argc)) }
    }

    object Sphere : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val c = args.getVec3(0, argc)
            val r = args.getDouble(1, argc)
            return wrap { NoiseExpr.sphere(c.x, c.y, c.z, r) }
        }
    }

    object Torus : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 40
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val c = args.getVec3(0, argc)
            val majorR = args.getDouble(1, argc)
            val minorR = args.getDouble(2, argc)
            return wrap { NoiseExpr.torus(c.x, c.y, c.z, majorR, minorR) }
        }
    }

    object Add : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.add(args.getNoise(0, argc).expr, args.getNoise(1, argc).expr) }
    }

    object Mul : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.mul(args.getNoise(0, argc).expr, args.getNoise(1, argc).expr) }
    }

    object Scale : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.scale(args.getNoise(0, argc).expr, args.getDouble(1, argc)) }
    }

    object Bias : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.bias(args.getNoise(0, argc).expr, args.getDouble(1, argc)) }
    }

    object Min : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.minOf(args.getNoise(0, argc).expr, args.getNoise(1, argc).expr) }
    }

    object Max : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.maxOf(args.getNoise(0, argc).expr, args.getNoise(1, argc).expr) }
    }

    object Clamp : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 50
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.clamp(args.getNoise(0, argc).expr, args.getDouble(1, argc), args.getDouble(2, argc)) }
    }

    object Warp : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = MediaConstants.DUST_UNIT / 20
        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            wrap { NoiseExpr.warp(args.getNoise(0, argc).expr, args.getNoise(1, argc).expr, args.getDouble(2, argc)) }
    }
}
