package cn.xm1221.MieHexRevolution.casting.actions.ideawork

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getIntBetween
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport.getNoise
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import net.minecraft.Util
import net.minecraft.world.phys.Vec3

/**
 * `[NoiseIota, Vec(origin), Num(radius 2..24), Num(durationSec 1..120)] -> [RenderIota]`
 * Samples a 16x16 surface mesh of the [NoiseExpr] isosurface and projects it as a [RenderIota].
 */
class OpPreviewNoise : SpellAction {
    override val argc: Int get() = 4

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val noise = args.getNoise(0, argc)
        val origin = args.getVec3(1, argc)
        env.assertVecInRange(origin)
        val radius = args.getIntBetween(2, 2, 24, argc)
        val durationSec = args.getIntBetween(3, 1, 120, argc)

        val grid = 16
        val points = ArrayList<Vec3>(grid * grid)
        val step = (2.0 * radius) / (grid - 1).toDouble()
        val expr = noise.expr

        for (rz in 0 until grid) {
            val dz = -radius + rz * step
            for (rx in 0 until grid) {
                val dx = -radius + rx * step
                var hitY = 0.0
                for (dy in radius downTo -radius) {
                    if (expr.eval(dx, dy.toDouble(), dz) > 0.0) {
                        hitY = dy.toDouble()
                        break
                    }
                }
                points.add(Vec3(origin.x + dx, origin.y + hitY, origin.z + dz))
            }
        }

        val palette = RealmPalette.fromEnv(env)
        val shape = RenderShape.Surface(grid, grid, points)
        val style = RenderStyle(
            rgb = IdeaRealmRuntime.rgbToVec3(palette.primaryRgb),
            alpha = 0.85f,
            width = 0.04f,
            glow = 1.0f,
            pigment = env.pigment,
        )
        val durationTicks = durationSec * 20L
        val cost = AbstractDraw.dustToMedia(0.5 + radius * 0.05)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val id = try {
                        MieRender.add(env.world, owner, shape, style, durationTicks)
                    } catch (e: MieRenderException) {
                        throw MishapRenderLimit.from(e)
                    }
                    val handle = RenderIota(
                        RenderIota.Data(
                            id = id,
                            kind = RenderIota.Kind.SURFACE,
                            dimension = env.world.dimension().location(),
                            anchor = origin,
                            permanent = false,
                            colorRgb = palette.primaryRgb,
                        ),
                    )
                    return image.copy(stack = image.stack + handle)
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(origin, 1.4, 16)),
        )
    }
}
