package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.WindowMesh

/**
 * 任意 3D 三角网格观察窗：
 * `[trianglePoints: List<Vec3>, targetSpec: List, style: List, durationSec: Double] -> RenderIota`
 */
class OpRenderPlaneWindow : AbstractDraw() {
    override val argc: Int get() = 4

    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val maxVerts = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(2) * 3
        val pts = readVecListInRange(args, 0, argc, env, minSize = 3, requireMultipleOf = 3, maxSize = maxVerts)

        val mesh = WindowMesh.Triangles(pts)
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
        for (i in pts.indices step 3) {
            val e1 = pts[i + 1].subtract(pts[i])
            val e2 = pts[i + 2].subtract(pts[i])
            area += 0.5 * e1.cross(e2).length()
        }
        val cost = dustToMedia(BASE_DUST + area * effSec * WINDOW_PER_AREA_SEC)

        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.WINDOW,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(basis.origin, 1.1, 14)),
        )
    }
}
