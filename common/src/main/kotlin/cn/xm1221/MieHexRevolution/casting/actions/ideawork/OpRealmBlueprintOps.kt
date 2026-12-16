package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmBlueprintIota
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getRealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset

object OpRealmBlueprintOps {
    private val COST_LOW = (MediaConstants.DUST_UNIT * 0.05).toLong()
    private val COST_BIND = (MediaConstants.DUST_UNIT * 0.1).toLong()

    /** `[] -> [RealmBlueprint]` */
    object Empty : ConstMediaAction {
        override val argc: Int get() = 0
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            listOf(RealmBlueprintIota(RealmBlueprint()))
    }

    /** `[] -> [RealmBlueprint]` (void preset blueprint) */
    object Void : ConstMediaAction {
        override val argc: Int get() = 0
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> =
            listOf(RealmBlueprintIota(RealmBlueprint(voidMode = true)))
    }

    /** `[RealmBlueprint, Num(slot 0..5), NoiseMap | Null] -> [RealmBlueprint]` */
    object BindSlot : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = COST_BIND

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val slot = args.getIntBetween(1, 0, 5, argc)
            val channel = NoiseChannel.fromSlot(slot)
                ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.5")
            val third = args[2]
            val map = when (third) {
                is NullIota -> null
                is NoiseMapIota -> third.map
                else -> throw MishapInvalidIota.ofType(third, argc - 3, "noise_map_or_null")
            }
            return listOf(RealmBlueprintIota(bp.withChannel(channel, map)))
        }
    }

    /** `[RealmBlueprint, Num(seaLevel -64..319)] -> [RealmBlueprint]` */
    object SetSeaLevel : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val level = args.getIntBetween(1, -64, 319, argc)
            return listOf(RealmBlueprintIota(bp.withSeaLevel(level)))
        }
    }

    /** `[RealmBlueprint, Num(sky 0..4) | Null] -> [RealmBlueprint]` */
    object SetSky : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val bp = args.getRealmBlueprint(0, argc).blueprint
            val preset = when (args[1]) {
                is NullIota -> null
                else -> {
                    val idx = args.getIntBetween(1, 0, 4, argc)
                    RealmSkyPreset.fromIndex(idx)
                        ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.4")
                }
            }
            return listOf(RealmBlueprintIota(bp.withSkyPreset(preset)))
        }
    }
}
