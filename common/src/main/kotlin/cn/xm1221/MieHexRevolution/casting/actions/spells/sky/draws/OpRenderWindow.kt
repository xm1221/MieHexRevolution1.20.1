package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.WindowMesh

/**
 * 任意多边形轮廓观察窗（也支持传入已有观察窗 [RenderIota] 复制其内容/形状/样式/时长，并按需覆盖）：
 * `[outlinePoints | windowIota | newCenterVec | Null, targetSpec | windowIota | Null, style | Null, durationSec | Null] -> RenderIota`
 */
class OpRenderWindow : AbstractDraw() {
    override val argc: Int get() = 4

    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val shapeSource = (args[0] as? RenderIota)?.let {
            resolveWindowHandle(it, args[0], argc - 1, env)
        }
        val parsedTarget = parseWindowTargetWithSource(args, 1, argc, env, fallbackWindow = shapeSource)
        val template = shapeSource ?: parsedTarget.source

        val geom = when {
            shapeSource != null -> cloneWindowGeometry(shapeSource.window, null, env)
            args[0] is NullIota && template != null -> cloneWindowGeometry(template.window, null, env)
            args[0] is Vec3Iota && template != null -> {
                val center = (args[0] as Vec3Iota).vec3
                if (!isFiniteVec(center)) {
                    throw MishapInvalidIota.of(args[0], argc - 1, "render_vec_list")
                }
                cloneWindowGeometry(template.window, center, env)
            }
            else -> {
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
                WindowGeometry(mesh, basis.origin, basis.right, basis.up, basis.isPlanar)
            }
        }

        val style = parseStyle(args, 2, argc, env, fallback = template?.entry?.style)
        val (durationTicks, effSec) = parseDuration(
            args, 3, argc,
            fallbackEntry = template?.entry,
            fallbackGameTime = template?.gameTime ?: env.world.gameTime,
        )

        val target = parsedTarget.spec
        val shape = RenderShape.Window(
            mesh = geom.mesh,
            origin = geom.origin,
            right = geom.right,
            up = geom.up,
            isPlanar = geom.isPlanar,
            targetOrigin = target.targetOrigin,
            targetRight = target.targetRight,
            targetUp = target.targetUp,
            vistaId = target.vistaId,
            targetDimension = target.targetDimension,
        )
        precheckExtent(shape.maxExtent())

        val area = windowMeshArea(geom.mesh)
        val cost = dustToMedia(BASE_DUST + area * effSec * WINDOW_PER_AREA_SEC)

        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.WINDOW,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(geom.origin, 1.0, 14)),
        )
    }
}
