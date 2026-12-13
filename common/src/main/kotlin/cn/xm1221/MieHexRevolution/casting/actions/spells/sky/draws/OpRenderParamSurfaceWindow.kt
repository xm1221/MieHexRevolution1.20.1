package cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.castables.Action
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.OperationResult
import at.petrak.hexcasting.api.casting.eval.sideeffects.OperatorSideEffect
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.getList
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.NullIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughMedia
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.frame.FrameParamSurface
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import net.minecraft.Util

/**
 * 参数曲面观察窗（`targetSpec` 也支持传入已有观察窗 [RenderIota] 复用内容与默认样式/时长；
 * 若将 `fn/uSpec/vSpec` 置为 `Null` 或将 `fn` 置为新中心向量，则直接复制该窗网格）：
 * `[fn | Vec3 | Null, uSpec | Null, vSpec | Null, targetSpec | windowIota, style | Null, durationSec | Null] -> RenderIota`
 */
class OpRenderParamSurfaceWindow : Action {
    private val argc = 6

    override fun operate(
        env: CastingEnvironment,
        image: CastingImage,
        continuation: SpellContinuation,
    ): OperationResult {
        val stack = image.stack.toMutableList()
        if (argc > stack.size) throw MishapNotEnoughArgs(argc, stack.size)
        val args = stack.takeLast(argc)
        repeat(argc) { stack.removeLast() }

        val shapeSource = (args[0] as? RenderIota)?.let {
            AbstractDraw.resolveWindowHandle(it, args[0], argc - 1, env)
        }
        val parsedTarget = AbstractDraw.parseWindowTargetWithSource(args, 3, argc, env, fallbackWindow = shapeSource)
        val template = shapeSource ?: parsedTarget.source
        val style = AbstractDraw.parseStyle(args, 4, argc, env, fallback = template?.entry?.style)
        val (durationTicks, effSec) = AbstractDraw.parseDuration(
            args, 5, argc,
            fallbackEntry = template?.entry,
            fallbackGameTime = template?.gameTime ?: env.world.gameTime,
        )
        if (durationTicks < 0L) {
            AbstractDraw.precheckPermanentLimit(env, env.castingEntity?.uuid ?: Util.NIL_UUID)
        }

        if (template != null && (shapeSource != null || args[0] is NullIota || args[0] is Vec3Iota) && args[1] is NullIota && args[2] is NullIota) {
            val newCenter = if (shapeSource == null) (args[0] as? Vec3Iota)?.vec3 else null
            if (newCenter != null && !AbstractDraw.isFiniteVec(newCenter)) {
                throw MishapInvalidIota.of(args[0], argc - 1, "render_vec_list")
            }
            val geom = AbstractDraw.cloneWindowGeometry((shapeSource ?: template).window, newCenter, env)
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
            AbstractDraw.precheckExtent(shape.maxExtent())
            val area = AbstractDraw.windowMeshArea(geom.mesh)
            val cost = AbstractDraw.dustToMedia(AbstractDraw.BASE_DUST + area * effSec * AbstractDraw.WINDOW_PER_AREA_SEC)
            if (env.extractMedia(cost, true) > 0L) {
                throw MishapNotEnoughMedia(cost)
            }
            val spell = object : RenderedSpell {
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
                            kind = RenderIota.Kind.WINDOW,
                            dimension = env.world.dimension().location(),
                            anchor = shape.anchorPos(),
                            permanent = durationTicks < 0L,
                            colorRgb = AbstractDraw.previewColor(style),
                        ),
                    )
                    return image.copy(stack = image.stack.appended(handle))
                }
            }
            return OperationResult(
                image.withUsedOp().copy(stack = TreeList.from(stack)),
                sideEffects = listOf(
                    OperatorSideEffect.ConsumeMedia(cost),
                    OperatorSideEffect.AttemptSpell(spell),
                    OperatorSideEffect.Particles(ParticleSpray.burst(geom.origin, 1.2, 16)),
                ),
                newContinuation = continuation,
                sound = HexEvalSounds.SPELL.get(),
            )
        }

        val code = args.getList(0, argc)
        val (uStart, uEnd, uSteps) = OpRenderParamSurface.parseRangeSpec(args, 1, argc)
        val (vStart, vEnd, vSteps) = OpRenderParamSurface.parseRangeSpec(args, 2, argc)

        val maxPoints = MielibServerConfig.config.renderMaxPointsPerShape.coerceAtLeast(4)
        val total = uSteps.toLong() * vSteps.toLong()
        if (total > maxPoints.toLong()) {
            throw MishapRenderLimit(
                MieRenderException.Reason.INVALID_SHAPE,
                "Too many surface samples: $total/$maxPoints",
            )
        }

        val baseStack = TreeList.from(stack)
        val frame = FrameParamSurface(
            code = code,
            uStart = uStart,
            uEnd = uEnd,
            uSteps = uSteps,
            vStart = vStart,
            vEnd = vEnd,
            vSteps = vSteps,
            nextLinearIdx = 1,
            style = style,
            durationTicks = durationTicks,
            effSec = effSec,
            baseStack = baseStack,
            accPoints = emptyList(),
            windowTarget = parsedTarget.spec,
        )
        val newCont = continuation
            .pushFrame(frame)
            .pushFrame(FrameEvaluate(code, true))

        return OperationResult(
            image.withUsedOp().copy(stack = baseStack.appended(DoubleIota(uStart)).appended(DoubleIota(vStart))),
            sideEffects = emptyList(),
            newContinuation = newCont,
            sound = HexEvalSounds.THOTH.get(),
        )
    }
}
