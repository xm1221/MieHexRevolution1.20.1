package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.misc.MediaConstants
import cn.xm1221.MieHexRevolution.api.casting.iota.NoiseMapIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import net.minecraft.core.BlockPos
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.Vec3

object OpRealmKeystoneOps {
    private val COST_CONFIG = (MediaConstants.DUST_UNIT * 0.25).toLong()

    private fun resolveKeystone(env: CastingEnvironment, pos: BlockPos): RealmKeystoneBlockEntity {
        env.assertPosInRange(pos)
        return env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_KEYSTONE, "${pos.x},${pos.y},${pos.z}")
    }

    /** `[Vec(keystonePos), Num(slot 0..5), NoiseMap | Null] -> []` */
    object BindNoise : SpellAction {
        override val argc: Int get() = 3

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val pos = args.getBlockPos(0, argc)
            val be = resolveKeystone(env, pos)
            if (be.isCreated || be.isReturnGate) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
            }
            val slot = args.getIntBetween(1, 0, 5, argc)
            NoiseChannel.fromSlot(slot)
                ?: throw MishapInvalidIota.of(args[1], argc - 2, "int.between.0.5")
            val map = when (val third = args[2]) {
                is NullIota -> null
                is NoiseMapIota -> third.map
                else -> throw MishapInvalidIota.ofType(third, argc - 3, "noise_map_or_null")
            }
            val center = Vec3.atCenterOf(pos).add(0.0, 1.0, 0.0)
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val current = env.world.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return
                        if (current.bindNoiseChannel(slot, map)) {
                            env.world.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.8f, 1.25f)
                        }
                    }
                },
                cost = COST_CONFIG,
                particles = listOf(ParticleSpray.burst(center, 1.1, 14)),
            )
        }
    }
}
