package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.WindowMesh

/**
 * 任意多边形轮廓观察窗：
 * `[outlinePoints: List<Vec3>, targetSpec: List, style: List, durationSec: Double] -> RenderIota`
 */
class OpRenderWindow : AbstractDraw() {
    override val argc: Int get() = 4

    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val rawPts = readVecListInRange(args, 0, argc, env, minSize = 3)
        val pts = dedupPolyline(rawPts).toMutableList()
        if (pts.size > 1 && pts.first().distanceToSqr(pts.last()) < 1.0e-10) {
            pts.removeLast()
        }
        if (pts.size < 3) {
            throw MishapRenderLimit(MieRenderException.Reason.INVALID_SHAPE, "Window outline requires >= 3 distinct points")
        }

        val mesh = WindowMesh.Outline(pts)
        val basis = mesh.computeBasis()
        val target = parseWindowTarget(args, 1, argc, env)
        val style = parseStyle(args, 2, argc, env)
        val (durationTicks, effSec) = parseDuration(args, 3, argc)

        val shape = RenderShape.Window(
            mesh = mesh,
            origin = basis.origin,
            right = basis.right,
            up = basis.up,
            isPlanar = basis.isPlanar,
            targetOrigin = target.targetOrigin,
            targetRight = target.targetRight,
            targetUp = target.targetUp,
            vistaId = target.vistaId,
        )
        precheckExtent(shape.maxExtent())

        var area = 0.0
        for (i in 1 until pts.size - 1) {
            area += 0.5 * pts[i].subtract(pts[0]).cross(pts[i + 1].subtract(pts[0])).length()
        }
        val cost = dustToMedia(BASE_DUST + area * effSec * WINDOW_PER_AREA_SEC)

        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.WINDOW,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(basis.origin, 1.0, 14)),
        )
    }
}
