package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getDoubleBetween
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoiseMap
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import kotlin.math.roundToLong

object OpNoiseMapOps {
    private val COST_LOW = (MediaConstants.DUST_UNIT * 0.05).toLong()

    /** `[Num(seed)] -> [NoiseMap]` (canonical `[-1, 1]` 2D Simplex fBm field) */
    object Create : ConstMediaAction {
        override val argc: Int get() = 1
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val seed = args.getDouble(0, argc).roundToLong()
            return listOf(NoiseMapIota(NoiseMap.create(seed)))
        }
    }

    /**
     * `[Num(channel 0..5)] -> [NoiseMap]`
     * Extracts the current dimension's noise map for channel 0..5 (Height/Temp/Humidity/Continents/Erosion/Weirdness):
     * - Inside an Idea Realm: returns its actual bound [NoiseMap] (preserving painted strokes), or a
     *   deterministic channel-salted map derived from the realm's seed.
     * - Inside Overworld / Nether / End / other dimensions: returns a deterministic normalized `[-1, 1]`
     *   [NoiseMap] seeded from the world seed, dimension ID, and channel.
     */
    object WorldNoise : ConstMediaAction {
        override val argc: Int get() = 1
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val slot = args.getIntBetween(0, 0, 5, argc)
            val channel = NoiseChannel.fromSlot(slot) ?: NoiseChannel.HEIGHT
            val world = env.world
            val dimId = world.dimension().location()
            val meta = IdeaRealmSavedData.get(world.server).get(dimId)
            val bp = meta?.blueprintTag?.let { RealmBlueprint.fromTag(it) }
            val existing = bp?.channels?.get(channel)
            if (existing != null) {
                return listOf(NoiseMapIota(existing))
            }
            val baseSeed = meta?.worldSeed ?: world.seed
            val dimSalt = dimId.toString().hashCode().toLong() * 0x9E3779B97F4A7C15UL.toLong()
            val chSalt = (channel.slot.toLong() + 1L) * 0xBF58476D1CE4E5B9UL.toLong()
            val derived = NoiseMap.create(baseSeed xor dimSalt xor chSalt).boundToChannel(channel)
            return listOf(NoiseMapIota(derived))
        }
    }

    /** `[NoiseMap, Vec(x, _, z)] -> [Num]` (samples normalized `[-1, 1]` value at world XZ) */
    object Sample : ConstMediaAction {
        override val argc: Int get() = 2
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val map = args.getNoiseMap(0, argc).map
            val pos = args.getVec3(1, argc)
            val channel = map.channelHint ?: NoiseChannel.HEIGHT
            val v = map.sampleNormalized(pos.x, pos.z, channel)
            return listOf(DoubleIota(v))
        }
    }

    /** `[NoiseMap(a), NoiseMap(b), Num(weight 0..1)] -> [NoiseMap]` */
    object Blend : ConstMediaAction {
        override val argc: Int get() = 3
        override val mediaCost: Long get() = COST_LOW

        override fun execute(args: List<Iota>, env: CastingEnvironment): List<Iota> {
            val a = args.getNoiseMap(0, argc).map
            val b = args.getNoiseMap(1, argc).map
            val w = args.getDoubleBetween(2, 0.0, 1.0, argc)
            return listOf(NoiseMapIota(a.withBlend(b, w)))
        }
    }
}
