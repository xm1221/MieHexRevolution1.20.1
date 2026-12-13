package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieLib.render.RenderShape

class OpRenderLine : AbstractDraw() {
    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val rawPoints = readVecListInRange(args, 0, argc, env, minSize = 2)
        val points = dedupPolyline(rawPoints)
        if (points.size < 2) {
            throw MishapInvalidIota.of(args[0], argc - 1, "render_vec_list")
        }
        val style = parseStyle(args, 1, argc, env)
        val (durationTicks, effSec) = parseDuration(args, 2, argc)

        val shape = RenderShape.Polyline(points)
        precheckExtent(shape.maxExtent())

        val length = polylineLength(points)
        val cost = dustToMedia(BASE_DUST + length * effSec * LINE_PER_BLOCK_SEC)
        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.LINE,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(shape.anchorPos(), 0.8, 12)),
        )
    }
}
