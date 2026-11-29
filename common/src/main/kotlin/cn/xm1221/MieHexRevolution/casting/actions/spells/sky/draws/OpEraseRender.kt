package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieLib.render.MieRender
import net.minecraft.Util
import net.minecraft.world.phys.Vec3

object OpEraseRender {
    object Single : SpellAction {
        override val argc: Int get() = 1

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val raw = args[0]
            val ids = when (raw) {
                is RenderIota -> listOf(raw.data.id)
                is ListIota -> {
                    val out = ArrayList<Long>()
                    for (item in raw.list) {
                        if (item !is RenderIota) {
                            throw MishapInvalidIota.of(raw, 0, "render_handle_or_list")
                        }
                        out.add(item.data.id)
                    }
                    out
                }
                else -> throw MishapInvalidIota.of(raw, 0, "render_handle_or_list")
            }

            val center = env.castingEntity?.position() ?: Vec3.ZERO
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
                        for (id in ids) {
                            MieRender.remove(env.world, owner, id)
                        }
                    }
                },
                cost = AbstractDraw.dustToMedia(AbstractDraw.ERASE_DUST * ids.size.coerceAtLeast(1)),
                particles = listOf(ParticleSpray.burst(center, 1.0, 10)),
            )
        }
    }

    object All : SpellAction {
        override val argc: Int get() = 0

        override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
            val center = env.castingEntity?.position() ?: Vec3.ZERO
            return SpellAction.Result(
                effect = object : RenderedSpell {
                    override fun cast(env: CastingEnvironment) {
                        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
                        MieRender.removeAll(env.world, owner)
                    }
                },
                cost = AbstractDraw.dustToMedia(AbstractDraw.ERASE_DUST),
                particles = listOf(ParticleSpray.burst(center, 1.5, 16)),
            )
        }
    }
}
