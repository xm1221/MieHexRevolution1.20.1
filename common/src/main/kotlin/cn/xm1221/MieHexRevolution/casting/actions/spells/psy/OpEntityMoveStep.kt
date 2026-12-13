package cn.xm1221.MieHexRevolution.casting.actions.spells.psy

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getLivingEntityButNotArmorStand
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapEntityTooFarAway
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapOthersName
import net.minecraft.server.level.ServerPlayer

class OpEntityMoveStep : SpellAction {
    override val argc: Int
        get() = 2

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): SpellAction.Result {
        val target = args.getLivingEntityButNotArmorStand(env.world, 0, argc)
        val vec = args.getVec3(1, argc)
        if (!vec.x.isFinite() || !vec.y.isFinite() || !vec.z.isFinite()) {
            throw MishapInvalidIota.ofType(args[1], 0, "vector")
        }
        if (!env.isEntityInRange(target)) {
            throw MishapEntityTooFarAway(target)
        }
        if (target is ServerPlayer) {
            throw MishapOthersName(target)
        }
        val clamped = if (vec.lengthSqr() > MAX_STEP * MAX_STEP) {
            vec.normalize().scale(MAX_STEP)
        } else {
            vec
        }
        return SpellAction.Result(
            object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    target.travel(clamped)
                }
            },
            cost = 5,
            particles = listOf(ParticleSpray(target.position(), clamped, 2.0, 2.0, 20)),
        )
    }

    companion object {
        private const val MAX_STEP = 16.0
    }
}
