package cn.xm1221.MieHexRevolution.casting.frame

import at.petrak.hexcasting.api.casting.ParticleSpray
import at.petrak.hexcasting.api.casting.RenderedSpell
import at.petrak.hexcasting.api.casting.SpellList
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
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.api.casting.iota.RenderIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRenderLimit
import cn.xm1221.MieHexRevolution.casting.actions.spells.sky.draws.AbstractDraw
import cn.xm1221.MieLib.config.MielibServerConfig
import cn.xm1221.MieLib.render.MieRender
import cn.xm1221.MieLib.render.MieRenderException
import cn.xm1221.MieLib.render.RenderShape
import cn.xm1221.MieLib.render.RenderStyle
import cn.xm1221.MieLib.render.WindowMesh
import net.minecraft.Util
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.DoubleTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.phys.Vec3

/**
 * 参数曲面元运行帧：在当前施法环境中依次对 `(u, v)` 求值并构建网格曲面 [RenderShape.Surface]
 * 或参数曲面观察窗 [RenderShape.Window]。
 */
class FrameParamSurface(
    val code: SpellList,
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
    val baseStack: List<Iota>,
    val accPoints: List<Vec3>,
    val windowTarget: AbstractDraw.WindowTargetSpec? = null,
) : ContinuationFrame {
    override val type: ContinuationFrame.Type<*> get() = TYPE

    override fun breakDownwards(stack: List<Iota>): Pair<Boolean, List<Iota>> =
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
                .copy(stack = baseStack + DoubleIota(uVal) + DoubleIota(vVal))
            return CastResult(
                cast = ListIota(code),
                continuation = cont2,
                newData = nextImage,
                sideEffects = emptyList(),
                resolutionType = ResolvedPatternType.EVALUATED,
                sound = HexEvalSounds.THOTH,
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
                return image.copy(stack = image.stack + handle)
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
            sound = HexEvalSounds.SPELL,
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
        sound = HexEvalSounds.MISHAP,
    )

    override fun size(): Int = code.size() + baseStack.size + accPoints.size

    override fun serializeToNBT(): CompoundTag = CompoundTag().apply {
        put("code", IotaType.serialize(ListIota(code)))
        putDouble("u0", uStart)
        putDouble("u1", uEnd)
        putInt("uSteps", uSteps)
        putDouble("v0", vStart)
        putDouble("v1", vEnd)
        putInt("vSteps", vSteps)
        putInt("nextIdx", nextLinearIdx)
        put("style", style.toTag())
        putLong("dur", durationTicks)
        putDouble("effSec", effSec)
        put("base", IotaType.serialize(ListIota(baseStack)))
        val pts = ListTag()
        for (p in accPoints) {
            pts.add(writeVec(p))
        }
        put("pts", pts)
        if (windowTarget != null) {
            put("winTarget", CompoundTag().apply {
                put("orig", writeVec(windowTarget.targetOrigin))
                put("right", writeVec(windowTarget.targetRight))
                put("up", writeVec(windowTarget.targetUp))
                putLong("vista", windowTarget.vistaId)
                windowTarget.targetDimension?.let { putString("targetDim", it.toString()) }
            })
        }
    }

    private fun writeVec(v: Vec3): ListTag = ListTag().apply {
        add(DoubleTag.valueOf(v.x))
        add(DoubleTag.valueOf(v.y))
        add(DoubleTag.valueOf(v.z))
    }

    companion object {
        @JvmField
        val TYPE: ContinuationFrame.Type<FrameParamSurface> = object : ContinuationFrame.Type<FrameParamSurface> {
            override fun deserializeFromNBT(tag: CompoundTag, world: ServerLevel): FrameParamSurface {
                val code = (HexIotaTypes.LIST.deserialize(tag.getCompound("code"), world) ?: ListIota(emptyList())).list
                val base = (HexIotaTypes.LIST.deserialize(tag.getCompound("base"), world) ?: ListIota(emptyList())).list.toList()
                val ptsTag = tag.getList("pts", Tag.TAG_LIST.toInt())
                val pts = List(ptsTag.size) { i ->
                    val l = ptsTag.getList(i)
                    Vec3(l.getDouble(0), l.getDouble(1), l.getDouble(2))
                }
                val winTarget = if (tag.contains("winTarget", Tag.TAG_COMPOUND.toInt())) {
                    val wt = tag.getCompound("winTarget")
                    val targetDim = if (wt.contains("targetDim", Tag.TAG_STRING.toInt())) {
                        ResourceLocation.tryParse(wt.getString("targetDim"))
                    } else {
                        null
                    }
                    AbstractDraw.WindowTargetSpec(
                        targetOrigin = readVec(wt.getList("orig", Tag.TAG_DOUBLE.toInt())),
                        targetRight = readVec(wt.getList("right", Tag.TAG_DOUBLE.toInt())),
                        targetUp = readVec(wt.getList("up", Tag.TAG_DOUBLE.toInt())),
                        vistaId = wt.getLong("vista"),
                        targetDimension = targetDim,
                    )
                } else {
                    null
                }
                return FrameParamSurface(
                    code = code,
                    uStart = tag.getDouble("u0"),
                    uEnd = tag.getDouble("u1"),
                    uSteps = tag.getInt("uSteps"),
                    vStart = tag.getDouble("v0"),
                    vEnd = tag.getDouble("v1"),
                    vSteps = tag.getInt("vSteps"),
                    nextLinearIdx = tag.getInt("nextIdx"),
                    style = RenderStyle.fromTag(tag.getCompound("style")),
                    durationTicks = tag.getLong("dur"),
                    effSec = tag.getDouble("effSec"),
                    baseStack = base,
                    accPoints = pts,
                    windowTarget = winTarget,
                )
            }

            private fun readVec(l: ListTag): Vec3 =
                if (l.size < 3) Vec3.ZERO else Vec3(l.getDouble(0), l.getDouble(1), l.getDouble(2))
        }
    }
}
