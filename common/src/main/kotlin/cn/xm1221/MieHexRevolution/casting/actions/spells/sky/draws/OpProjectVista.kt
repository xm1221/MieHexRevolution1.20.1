package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getDouble
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import kotlin.math.max

class OpProjectVista : AbstractDraw() {
    override val argc: Int get() = 5

    override fun prepare(args: List<Iota>, env: CastingEnvironment): DrawSpec {
        val vista = args[0] as? VistaIota
            ?: throw MishapInvalidIota.ofType(args[0], argc - 1, "vista_iota")
        val sceneId = vista.data.sceneId
        val scene = MieRender.getVista(env.world.server, sceneId)
            ?: throw MishapRenderLimit(MieRenderException.Reason.VISTA_NOT_FOUND, sceneId.toString())

        val origin = args.getVec3(1, argc)
        env.assertVecInRange(origin)

        val scale = args.getDouble(2, argc)
        if (!scale.isFinite() || scale <= 0.0) {
            throw MishapInvalidIota.of(args[2], argc - 3, "double.positive")
        }

        val maxSide = max(scene.sizeX, max(scene.sizeY, scene.sizeZ))
        precheckExtent(maxSide * scale)

        val style = parseStyle(args, 3, argc, env)
        val (durationTicks, effSec) = parseDuration(args, 4, argc)

        val blockCount = scene.sizeX.toLong() * scene.sizeY.toLong() * scene.sizeZ.toLong()
        val cost = dustToMedia(BASE_DUST + blockCount * scale * effSec * VISTA_PROJECT_PER_BLOCK_SEC)
        return DrawSpec(
            shape = RenderShape.Vista(sceneId, origin, scale),
            kind = RenderIota.Kind.VISTA,
            style = style,
            durationTicks = durationTicks,
            cost = cost,
            particles = listOf(ParticleSpray.burst(origin, 1.2, 16)),
        )
    }
}
