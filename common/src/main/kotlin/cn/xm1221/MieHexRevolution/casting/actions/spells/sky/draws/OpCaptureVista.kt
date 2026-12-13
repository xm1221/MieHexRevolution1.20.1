package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.SpellAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.getVec3
import at.petrak.hexcasting.api.casting.iota.Iota
import cn.xm1221.MieHexRevolution.api.casting.iota.VistaIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderGlobalData
import net.minecraft.Util
import net.minecraft.core.BlockPos
import kotlin.math.max
import kotlin.math.min

class OpCaptureVista : SpellAction {
    override val argc: Int get() = 2

    override fun execute(args: List<Iota>, env: CastingEnvironment): SpellAction.Result {
        val vecA = args.getVec3(0, argc)
        val vecB = args.getVec3(1, argc)
        env.assertVecInRange(vecA)
        env.assertVecInRange(vecB)

        val posA = BlockPos.containing(vecA)
        val posB = BlockPos.containing(vecB)
        val sizeX = max(posA.x, posB.x) - min(posA.x, posB.x) + 1
        val sizeY = max(posA.y, posB.y) - min(posA.y, posB.y) + 1
        val sizeZ = max(posA.z, posB.z) - min(posA.z, posB.z) + 1

        val cfg = MielibServerConfig.config
        val maxSide = cfg.renderMaxVistaSide.coerceAtLeast(1)
        if (sizeX > maxSide || sizeY > maxSide || sizeZ > maxSide) {
            throw MishapRenderLimit(
                MieRenderException.Reason.VISTA_TOO_LARGE,
                "${sizeX}x${sizeY}x${sizeZ}/$maxSide",
            )
        }

        val owner = env.castingEntity?.uuid ?: Util.NIL_UUID
        val global = RenderGlobalData.get(env.world.server)
        if (global.countVistasByOwner(owner) >= cfg.renderMaxVistaScenesPerPlayer.coerceAtLeast(0) ||
            global.totalVistas() >= cfg.renderMaxVistaScenesTotal.coerceAtLeast(0)
        ) {
            throw MishapRenderLimit(MieRenderException.Reason.VISTA_LIMIT_EXCEEDED, "")
        }

        val blockCount = sizeX.toLong() * sizeY.toLong() * sizeZ.toLong()
        val cost = AbstractDraw.dustToMedia(
            AbstractDraw.CAPTURE_BASE_DUST + blockCount * AbstractDraw.CAPTURE_PER_BLOCK_DUST,
        )
        val center = vecA.add(vecB).scale(0.5)

        return SpellAction.Result(
            effect = object : RenderedSpell {
                override fun cast(env: CastingEnvironment) {}

                override fun cast(env: CastingEnvironment, image: CastingImage): CastingImage {
                    val actualOwner = env.castingEntity?.uuid ?: Util.NIL_UUID
                    val sceneId = try {
                        MieRender.captureVista(env.world, actualOwner, posA, posB)
                    } catch (e: MieRenderException) {
                        throw MishapRenderLimit.from(e)
                    }
                    val handle = VistaIota(
                        VistaIota.Data(
                            sceneId = sceneId,
                            sizeX = sizeX,
                            sizeY = sizeY,
                            sizeZ = sizeZ,
                            sourceDim = env.world.dimension().location(),
                            sourceCenter = center,
                        ),
                    )
                    return image.copy(stack = image.stack.appended(handle))
                }
            },
            cost = cost,
            particles = listOf(ParticleSpray.burst(center, 1.5, 20)),
        )
    }
}
