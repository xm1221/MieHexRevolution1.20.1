package cn.xm1221.MieHexRevolution.casting.actions.spells

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBool
import at.petrak.hexcasting.api.casting.getEntity
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadCaster
import at.petrak.hexcasting.api.casting.mishaps.MishapEntityTooFarAway
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import kotlin.math.abs
import kotlin.math.pow

class OpEntityInteract : SpellAction {
    override val argc: Int
        get() = 2

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): SpellAction.Result {
        val target = args.getEntity(env.world, 0, argc)
        val ops = args.getBool(1, argc)
        val caster = env.castingEntity
        if (caster !is Player) {
            throw MishapBadCaster()
        }
        if (target.level() !== caster.level()) {
            throw MishapEntityTooFarAway(target)
        }
        val dx = abs(target.x - caster.x)
        val dz = abs(target.z - caster.z)
        if (!dx.isFinite() || !dz.isFinite()) {
            throw MishapEntityTooFarAway(target)
        }
        val cost: Long = 2.0.pow(dx.toLong() + dz.toLong().toDouble()).toLong()
        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    if (target.isRemoved || target.level() !== caster.level()) return
                    if (ops) {
                        caster.attack(target)
                    } else {
                        target.interact(caster, env.otherHand)
                        if (target is LivingEntity) {
                            caster.getItemInHand(env.otherHand).interactLivingEntity(caster, target, env.otherHand)
                        }
                    }
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray(target.position(), caster.lookAngle, 2.0, 2.0, 20)),
        )
    }
}
