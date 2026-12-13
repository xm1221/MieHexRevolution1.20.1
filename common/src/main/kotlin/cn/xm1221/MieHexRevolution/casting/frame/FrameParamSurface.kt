package cn.xm1221.MieHexRevolution.casting.frame

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.eval.CastResult
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.ResolvedPatternType
import at.petrak.hexcasting.api.casting.eval.sideeffects.OperatorSideEffect
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM
import at.petrak.hexcasting.api.casting.eval.vm.ContinuationFrame
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.iota.DoubleIota
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.Vec3Iota
import at.petrak.hexcasting.api.casting.mishaps.Mishap
import at.petrak.hexcasting.api.casting.mishaps.MishapInvalidIota
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughArgs
import at.petrak.hexcasting.api.casting.mishaps.MishapNotEnoughMedia
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import cn.xm1221.MieLib.render.WindowMesh
import com.mojang.serialization.Codec
import com.mojang.serialization.MapCodec
import com.mojang.serialization.codecs.RecordCodecBuilder
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.RegistryFriendlyByteBuf
import net.minecraft.network.codec.ByteBufCodecs
import net.minecraft.network.codec.StreamCodec
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3
import java.util.Optional

/**
 * 参数曲面元运行帧：在当前施法环境中依次对 `(u, v)` 求值并构建网格曲面 [RenderShape.Surface]
 * 或参数曲面观察窗 [RenderShape.Window]。
 */
class FrameParamSurface(
    val code: TreeList<Iota>,
    val uStart: Double,
    val uEnd: Double,
    val uSteps: Int,
    val vStart: Double,
    val vEnd: Double,
    val vSteps: Int,
    val nextLinearIdx: Int,
    val style: RenderStyle,
    val durationTicks: Long,
    val effSec: Double,
    val baseStack: TreeList<Iota>,
    val accPoints: List<Vec3>,
    val windowTarget: AbstractDraw.WindowTargetSpec? = null,
) : ContinuationFrame {
    override val type: ContinuationFrame.Type<*> get() = TYPE

    override fun breakDownwards(stack: TreeList<Iota>): Pair<Boolean, TreeList<Iota>> =
        true to baseStack

    override fun evaluate(
        continuation: SpellContinuation,
        level: ServerLevel,
        harness: CastingVM,
    ): CastResult {
        val curStack = harness.image.stack
        if (curStack.isEmpty()) {
            return mishapResult(MishapNotEnoughArgs(1, 0), continuation, harness.image)
        }
        val top = curStack.last()
        if (top !is Vec3Iota) {
            return mishapResult(MishapInvalidIota.ofType(top, 0, "vector"), continuation, harness.image)
        }
        val v = top.vec3
        if (!v.x.isFinite() || !v.y.isFinite() || !v.z.isFinite()) {
            return mishapResult(MishapInvalidIota.ofType(top, 0, "vector"), continuation, harness.image)
        }
        try {
            harness.env.assertVecInRange(v)
        } catch (m: Mishap) {
            return mishapResult(m, continuation, harness.image)
        }

        val newAcc = ArrayList<Vec3>(accPoints.size + 1).apply {
            addAll(accPoints)
            add(v)
        }

        val total = uSteps * vSteps
        if (nextLinearIdx < total) {
            val iu = nextLinearIdx / vSteps
            val iv = nextLinearIdx % vSteps
            val uVal = uStart + (uEnd - uStart) * iu / (uSteps - 1).toDouble()
            val vVal = vStart + (vEnd - vStart) * iv / (vSteps - 1).toDouble()
            val cont2 = continuation
                .pushFrame(
                    FrameParamSurface(
                        code, uStart, uEnd, uSteps, vStart, vEnd, vSteps,
                        nextLinearIdx + 1, style, durationTicks, effSec, baseStack, newAcc, windowTarget,
                    ),
                )
                .pushFrame(FrameEvaluate(code, true))
            val nextImage = harness.image
                .withUsedOp()
                .withResetEscape()
                .copy(stack = baseStack.appended(DoubleIota(uVal)).appended(DoubleIota(vVal)))
            return CastResult(
                cast = ListIota(code),
                continuation = cont2,
                newData = nextImage,
                sideEffects = emptyList(),
                resolutionType = ResolvedPatternType.EVALUATED,
                sound = HexEvalSounds.THOTH.get(),
            )
        }

        val shape: RenderShape
        val kind: RenderIota.Kind
        val area = surfaceArea(vSteps, uSteps, newAcc)
        val costPerArea: Double
        if (windowTarget != null) {
            val mesh = WindowMesh.Grid(cols = vSteps, rows = uSteps, points = newAcc)
            val basis = mesh.computeBasis()
            shape = RenderShape.Window(
                mesh = mesh,
                origin = basis.origin,
                right = basis.right,
                up = basis.up,
                isPlanar = basis.isPlanar,
                targetOrigin = windowTarget.targetOrigin,
                targetRight = windowTarget.targetRight,
                targetUp = windowTarget.targetUp,
                vistaId = windowTarget.vistaId,
                targetDimension = windowTarget.targetDimension,
            )
            kind = RenderIota.Kind.WINDOW
            costPerArea = AbstractDraw.WINDOW_PER_AREA_SEC
        } else {
            shape = RenderShape.Surface(cols = vSteps, rows = uSteps, points = newAcc)
            kind = RenderIota.Kind.SURFACE
            costPerArea = AbstractDraw.PLANE_PER_AREA_SEC
        }

        val maxExtent = MielibServerConfig.config.renderMaxShapeExtent
        if (!shape.maxExtent().isFinite() || shape.maxExtent() > maxExtent) {
            return mishapResult(
                MishapRenderLimit(MieRenderException.Reason.EXTENT_EXCEEDED, "%.1f/%.1f".format(shape.maxExtent(), maxExtent)),
                continuation,
                harness.image.copy(stack = baseStack),
            )
        }

        val cost = AbstractDraw.dustToMedia(AbstractDraw.BASE_DUST + area * effSec * costPerArea)
        if (harness.env.extractMedia(cost, true) > 0L) {
            return mishapResult(
                MishapNotEnoughMedia(cost),
                continuation,
                harness.image.copy(stack = baseStack),
            )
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
                        kind = kind,
                        dimension = env.world.dimension().location(),
                        anchor = shape.anchorPos(),
                        permanent = durationTicks < 0L,
                        colorRgb = AbstractDraw.previewColor(style),
                    ),
                )
                return image.copy(stack = image.stack.appended(handle))
            }
        }

        val sideEffects = listOf(
            OperatorSideEffect.ConsumeMedia(cost),
            OperatorSideEffect.AttemptSpell(spell),
            OperatorSideEffect.Particles(ParticleSpray.burst(shape.anchorPos(), 1.2, 16)),
        )
        return CastResult(
            cast = ListIota(code),
            continuation = continuation,
            newData = harness.image.withResetEscape().copy(stack = baseStack),
            sideEffects = sideEffects,
            resolutionType = ResolvedPatternType.EVALUATED,
            sound = HexEvalSounds.SPELL.get(),
        )
    }

    private fun surfaceArea(cols: Int, rows: Int, pts: List<Vec3>): Double {
        var area = 0.0
        for (r in 0 until rows - 1) {
            for (c in 0 until cols - 1) {
                val p00 = pts[r * cols + c]
                val p10 = pts[r * cols + c + 1]
                val p11 = pts[(r + 1) * cols + c + 1]
                val p01 = pts[(r + 1) * cols + c]
                area += 0.5 * p10.subtract(p00).cross(p11.subtract(p00)).length()
                area += 0.5 * p11.subtract(p00).cross(p01.subtract(p00)).length()
            }
        }
        return area
    }

    private fun mishapResult(
        mishap: Mishap,
        continuation: SpellContinuation,
        image: CastingImage,
    ): CastResult = CastResult(
        cast = ListIota(code),
        continuation = continuation,
        newData = image.withResetEscape(),
        sideEffects = listOf(OperatorSideEffect.DoMishap(mishap, Mishap.Context(null, null))),
        resolutionType = ResolvedPatternType.ERRORED,
        sound = HexEvalSounds.MISHAP.get(),
    )

    override fun size(): Int = code.size + baseStack.size + accPoints.size

    companion object {
        private val TREE_LIST_CODEC: Codec<TreeList<Iota>> =
            IotaType.TYPED_CODEC.listOf().xmap({ TreeList.from(it) }, { it.toList() })

        private val VEC3_CODEC: Codec<Vec3> = RecordCodecBuilder.create { inst ->
            inst.group(
                Codec.DOUBLE.fieldOf("x").forGetter { it.x },
                Codec.DOUBLE.fieldOf("y").forGetter { it.y },
                Codec.DOUBLE.fieldOf("z").forGetter { it.z },
            ).apply(inst, ::Vec3)
        }

        private val STYLE_CODEC: Codec<RenderStyle> =
            CompoundTag.CODEC.xmap({ RenderStyle.fromTag(it) }, { it.toTag() })

        private val WIN_TARGET_CODEC: Codec<AbstractDraw.WindowTargetSpec> = RecordCodecBuilder.create { inst ->
            inst.group(
                VEC3_CODEC.fieldOf("orig").forGetter(AbstractDraw.WindowTargetSpec::targetOrigin),
                VEC3_CODEC.fieldOf("right").forGetter(AbstractDraw.WindowTargetSpec::targetRight),
                VEC3_CODEC.fieldOf("up").forGetter(AbstractDraw.WindowTargetSpec::targetUp),
                Codec.LONG.fieldOf("vista").forGetter(AbstractDraw.WindowTargetSpec::vistaId),
                ResourceLocation.CODEC.optionalFieldOf("targetDim")
                    .forGetter { Optional.ofNullable(it.targetDimension) },
            ).apply(inst) { orig, right, up, vista, targetDim ->
                AbstractDraw.WindowTargetSpec(orig, right, up, vista, targetDim.orElse(null))
            }
        }

        private val MAP_CODEC: MapCodec<FrameParamSurface> = RecordCodecBuilder.mapCodec { inst ->
            inst.group(
                TREE_LIST_CODEC.fieldOf("code").forGetter { it.code },
                Codec.DOUBLE.fieldOf("u0").forGetter { it.uStart },
                Codec.DOUBLE.fieldOf("u1").forGetter { it.uEnd },
                Codec.INT.fieldOf("uSteps").forGetter { it.uSteps },
                Codec.DOUBLE.fieldOf("v0").forGetter { it.vStart },
                Codec.DOUBLE.fieldOf("v1").forGetter { it.vEnd },
                Codec.INT.fieldOf("vSteps").forGetter { it.vSteps },
                Codec.INT.fieldOf("nextIdx").forGetter { it.nextLinearIdx },
                STYLE_CODEC.fieldOf("style").forGetter { it.style },
                Codec.LONG.fieldOf("dur").forGetter { it.durationTicks },
                Codec.DOUBLE.fieldOf("effSec").forGetter { it.effSec },
                TREE_LIST_CODEC.fieldOf("base").forGetter { it.baseStack },
                VEC3_CODEC.listOf().fieldOf("pts").forGetter { it.accPoints },
                WIN_TARGET_CODEC.optionalFieldOf("winTarget").forGetter { Optional.ofNullable(it.windowTarget) },
            ).apply(inst) { code, u0, u1, uSteps, v0, v1, vSteps, nextIdx, style, dur, effSec, base, pts, winOpt ->
                FrameParamSurface(
                    code, u0, u1, uSteps, v0, v1, vSteps,
                    nextIdx, style, dur, effSec, base, pts, winOpt.orElse(null),
                )
            }
        }

        private val IOTA_LIST_STREAM: StreamCodec<RegistryFriendlyByteBuf, List<Iota>> =
            IotaType.TYPED_STREAM_CODEC.apply(ByteBufCodecs.list())

        private val STREAM_CODEC: StreamCodec<RegistryFriendlyByteBuf, FrameParamSurface> = StreamCodec.of(
            { buf, f ->
                IOTA_LIST_STREAM.encode(buf, f.code.toList())
                buf.writeDouble(f.uStart)
                buf.writeDouble(f.uEnd)
                buf.writeVarInt(f.uSteps)
                buf.writeDouble(f.vStart)
                buf.writeDouble(f.vEnd)
                buf.writeVarInt(f.vSteps)
                buf.writeVarInt(f.nextLinearIdx)
                buf.writeNbt(f.style.toTag(buf.registryAccess()))
                buf.writeVarLong(f.durationTicks)
                buf.writeDouble(f.effSec)
                IOTA_LIST_STREAM.encode(buf, f.baseStack.toList())
                buf.writeVarInt(f.accPoints.size)
                for (p in f.accPoints) {
                    buf.writeDouble(p.x)
                    buf.writeDouble(p.y)
                    buf.writeDouble(p.z)
                }
                val wt = f.windowTarget
                if (wt != null) {
                    buf.writeBoolean(true)
                    buf.writeDouble(wt.targetOrigin.x)
                    buf.writeDouble(wt.targetOrigin.y)
                    buf.writeDouble(wt.targetOrigin.z)
                    buf.writeDouble(wt.targetRight.x)
                    buf.writeDouble(wt.targetRight.y)
                    buf.writeDouble(wt.targetRight.z)
                    buf.writeDouble(wt.targetUp.x)
                    buf.writeDouble(wt.targetUp.y)
                    buf.writeDouble(wt.targetUp.z)
                    buf.writeVarLong(wt.vistaId)
                    val dim = wt.targetDimension
                    buf.writeBoolean(dim != null)
                    if (dim != null) buf.writeResourceLocation(dim)
                } else {
                    buf.writeBoolean(false)
                }
            },
            { buf ->
                val code = TreeList.from(IOTA_LIST_STREAM.decode(buf))
                val u0 = buf.readDouble()
                val u1 = buf.readDouble()
                val uSteps = buf.readVarInt()
                val v0 = buf.readDouble()
                val v1 = buf.readDouble()
                val vSteps = buf.readVarInt()
                val nextIdx = buf.readVarInt()
                val styleTag = buf.readNbt() ?: CompoundTag()
                val style = RenderStyle.fromTag(styleTag, buf.registryAccess())
                val dur = buf.readVarLong()
                val effSec = buf.readDouble()
                val base = TreeList.from(IOTA_LIST_STREAM.decode(buf))
                val ptsCount = buf.readVarInt()
                val pts = List(ptsCount) {
                    Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                }
                val winTarget = if (buf.readBoolean()) {
                    val orig = Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                    val right = Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                    val up = Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble())
                    val vistaId = buf.readVarLong()
                    val targetDim = if (buf.readBoolean()) buf.readResourceLocation() else null
                    AbstractDraw.WindowTargetSpec(orig, right, up, vistaId, targetDim)
                } else {
                    null
                }
                FrameParamSurface(
                    code, u0, u1, uSteps, v0, v1, vSteps,
                    nextIdx, style, dur, effSec, base, pts, winTarget,
                )
            },
        )

        @JvmField
        val TYPE: ContinuationFrame.Type<FrameParamSurface> = object : ContinuationFrame.Type<FrameParamSurface> {
            override fun codec(): MapCodec<FrameParamSurface> = MAP_CODEC

            override fun streamCodec(): StreamCodec<RegistryFriendlyByteBuf, FrameParamSurface> = STREAM_CODEC
        }
    }
}
