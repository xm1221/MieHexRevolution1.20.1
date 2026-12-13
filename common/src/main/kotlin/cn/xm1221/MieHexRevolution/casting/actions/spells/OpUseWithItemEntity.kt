package cn.xm1221.MieHexRevolution.casting.actions.spells

import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getBlockPos
import at.petrak.hexcasting.api.casting.getItemEntity
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadCaster
import at.petrak.hexcasting.ktxt.UseOnContext
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3

class OpUseWithItemEntity : SpellAction {
    override val argc: Int
        get() = 2

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): SpellAction.Result {
        val vec = args.getBlockPos(0, argc)
        val itemEntity = args.getItemEntity(env.world, 1, argc)
        val caster = env.castingEntity
        if (caster !is ServerPlayer) {
            throw MishapBadCaster()
        }
        env.assertPosInRangeForEditing(vec)
        env.assertEntityInRange(itemEntity)
        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {
                    if (itemEntity.isRemoved) return
                    val itemstack = itemEntity.item
                    if (itemstack.isEmpty) return
                    itemstack.useOn(
                        UseOnContext(
                            env.world,
                            caster,
                            env.otherHand,
                            itemstack,
                            BlockHitResult(Vec3.atCenterOf(vec), Direction.NORTH, vec, false),
                        ),
                    )
                    if (itemstack.isEmpty) {
                        itemEntity.discard()
                    } else {
                        itemEntity.setItem(itemstack)
                    }
                }
            },
            cost = 0,
            particles = listOf(),
        )
    }
}
