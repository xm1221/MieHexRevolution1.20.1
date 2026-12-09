package cn.xm1221.MieHexRevolution.casting.actions.spells

import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadCaster
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

class OpUseBlock : SpellAction {
    override val argc: Int
        get() = 1

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): SpellAction.Result {
        val vec = args.getBlockPos(0, argc)
        val caster = env.castingEntity
        if (caster !is ServerPlayer) {
            throw MishapBadCaster()
        }
        env.assertPosInRangeForEditing(vec)
        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    val blockstate = env.world.getBlockState(vec)
                    blockstate.use(
                        env.world,
                        caster,
                        env.otherHand,
                        BlockHitResult(Vec3.atCenterOf(vec), Direction.NORTH, vec, false),
                    )
                }
            },
            cost = 0,
            particles = listOf(),
        )
    }
}