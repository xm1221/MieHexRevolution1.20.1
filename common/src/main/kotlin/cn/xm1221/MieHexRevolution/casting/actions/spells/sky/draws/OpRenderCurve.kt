package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieLib.render.RenderShape
import net.minecraft.world.phys.Vec3

class OpRenderCurve : AbstractDraw() {
    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val controlPoints = readVecListInRange(args, 0, argc, env, minSize = 2)
        val style = parseStyle(args, 1, argc, env)
        val (durationTicks, effSec) = parseDuration(args, 2, argc)

        val sampled = sampleCatmullRom(controlPoints)
        val shape = RenderShape.Polyline(sampled)
        precheckExtent(shape.maxExtent())

        val length = polylineLength(sampled)
        val cost = dustToMedia(BASE_DUST + length * effSec * LINE_PER_BLOCK_SEC)
        return DrawSpec(
            shape = shape,
            kind = RenderIota.Kind.CURVE,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(shape.anchorPos(), 0.8, 12)),
        )
    }

    private fun sampleCatmullRom(points: List<Vec3>): List<Vec3> {
        val n = points.size
        if (n <= 2) return points
        val segments = n - 1
        val stepsPerSeg = (255 / segments).coerceIn(2, 10)
        val out = ArrayList<Vec3>(segments * stepsPerSeg + 1)

        for (i in 0 until segments) {
            val p0 = points[(i - 1).coerceAtLeast(0)]
            val p1 = points[i]
            val p2 = points[i + 1]
            val p3 = points[(i + 2).coerceAtMost(n - 1)]

            for (s in 0 until stepsPerSeg) {
                val t = s.toDouble() / stepsPerSeg
                out.add(catmullRomPoint(p0, p1, p2, p3, t))
            }
        }
        out.add(points.last())
        return out
    }

    private fun catmullRomPoint(p0: Vec3, p1: Vec3, p2: Vec3, p3: Vec3, t: Double): Vec3 {
        val t2 = t * t
        val t3 = t2 * t
        val x = 0.5 * ((2.0 * p1.x) + (-p0.x + p2.x) * t + (2.0 * p0.x - 5.0 * p1.x + 4.0 * p2.x - p3.x) * t2 + (-p0.x + 3.0 * p1.x - 3.0 * p2.x + p3.x) * t3)
        val y = 0.5 * ((2.0 * p1.y) + (-p0.y + p2.y) * t + (2.0 * p0.y - 5.0 * p1.y + 4.0 * p2.y - p3.y) * t2 + (-p0.y + 3.0 * p1.y - 3.0 * p2.y + p3.y) * t3)
        val z = 0.5 * ((2.0 * p1.z) + (-p0.z + p2.z) * t + (2.0 * p0.z - 5.0 * p1.z + 4.0 * p2.z - p3.z) * t2 + (-p0.z + 3.0 * p1.z - 3.0 * p2.z + p3.z) * t3)
        return Vec3(x, y, z)
    }
}
