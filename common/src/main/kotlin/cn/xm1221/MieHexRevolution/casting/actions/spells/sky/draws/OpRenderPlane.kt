package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieLib.render.RenderShape

class OpRenderPlane : AbstractDraw() {
    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val maxVerts = cn.xm1221.MieLib.config.MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(2) * 3
        val points = readVecListInRange(args, 0, argc, env, minSize = 3, requireMultipleOf = 3, maxSize = maxVerts)
        val style = parseStyle(args, 1, argc, env)
        val (durationTicks, effSec) = parseDuration(args, 2, argc)

        val shape = RenderShape.Polygon(points)
        precheckExtent(shape.maxExtent())

        var area = 0.0
        for (i in points.indices step 3) {
            val e1 = points[i + 1].subtract(points[i])
            val e2 = points[i + 2].subtract(points[i])
            area += 0.5 * e1.cross(e2).length()
        }
        val cost = dustToMedia(BASE_DUST + area * effSec * PLANE_PER_AREA_SEC)
        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.PLANE,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(shape.anchorPos(), 1.0, 14)),
        )
    }
}
