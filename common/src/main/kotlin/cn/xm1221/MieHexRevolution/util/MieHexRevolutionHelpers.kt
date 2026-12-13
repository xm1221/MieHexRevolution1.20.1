package cn.xm1221.MieHexRevolution.util

import at.petrak.hexcasting.api.casting.eval.CastResult
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.eval.ResolvedPatternType
import at.petrak.hexcasting.api.casting.eval.sideeffects.OperatorSideEffect
import at.petrak.hexcasting.api.casting.eval.vm.CastingImage
import at.petrak.hexcasting.api.casting.eval.vm.CastingVM
import at.petrak.hexcasting.api.casting.eval.vm.ContinuationFrame
import at.petrak.hexcasting.api.casting.eval.vm.FrameEvaluate
import at.petrak.hexcasting.api.casting.eval.vm.FrameFinishEval
import at.petrak.hexcasting.api.casting.eval.vm.SpellContinuation
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.iota.IotaType
import at.petrak.hexcasting.api.casting.iota.ListIota
import at.petrak.hexcasting.api.casting.iota.PatternIota
import at.petrak.hexcasting.api.casting.math.HexPattern
import at.petrak.hexcasting.api.utils.TreeList
import at.petrak.hexcasting.api.casting.mishaps.Mishap
import at.petrak.hexcasting.api.casting.mishaps.MishapEvalTooMuch
import at.petrak.hexcasting.api.casting.mishaps.MishapOthersName
import at.petrak.hexcasting.common.blocks.akashic.AkashicFloodfiller
import at.petrak.hexcasting.common.blocks.akashic.BlockAkashicRecord
import at.petrak.hexcasting.common.blocks.akashic.BlockEntityAkashicBookshelf
import at.petrak.hexcasting.common.lib.hex.HexEvalSounds
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import cn.xm1221.MieHexRevolution.networking.msg.MsgSyncImportKeysS2C
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.entity.player.Player
import net.minecraft.util.Mth
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * If the current cast has an [ImportsIota] bound in its [at.petrak.hexcasting.api.casting.eval.vm.CastingImage]
 * components and [this] pattern is one of its keys, evaluate to the bound value instead of the
 * pattern's usual action. Returns `null` to signal that the normal pattern execution should proceed.
 *
 * **This is the Hex 0.12 replacement for the old `PatternIota.userData` design, not a stub.**
 * Hex 0.12 deleted `CastingImage.userData`; per-cast state now has to be stored in a registered
 * [at.petrak.hexcasting.api.casting.eval.vm.ImageComponentType]. The import set is read/written
 * through [ImportsIota.COMPONENT], and the raw-mode toggle through [ImportsIota.RAW_COMPONENT]
 * (both registered in `MieHexRevolutionImageComponents`). There is deliberately no second
 * storage mechanism.
 *
 * Neither component is transient. Hex 0.12 calls
 * [at.petrak.hexcasting.api.casting.eval.vm.CastingImage.removeTransientComponents] at the end of
 * every `CastingVM.queueExecuteAndWrapIotas`, i.e. after every stroke / slate; a transient import
 * set would be gone before the next pattern is drawn. Being non-transient, they persist for the
 * whole staff cast (like the old `userData` and like ravenmind) and disappear when Hex clears the
 * staff image on stack clear.
 *
 * The client-side import tint does *not* use these components either: it is synchronized per
 * stroke over the network into [ClientImportKeys]. `MixinGuiSpellcasting` marks the stroke, and
 * MieLib's `DrawPatternHook` paints it.
 *
 * Firing an import consumes one op, and we apply the same op limit a normal cast has
 * ([at.petrak.hexcasting.api.casting.eval.CastingEnvironment.maxOpCount], MishapEvalTooMuch).
 * In 0.11.3 that check only ran inside `PatternIota.lookupAndOperate` for the normal action path,
 * which this import path never reaches -- so without the check here, a bound function that
 * (transitively) calls its own key would grow the continuation forever and exhaust the heap.
 */
fun PatternIota.executeWithImports(vm: CastingVM?, world: ServerLevel?, continuation: SpellContinuation?): CastResult? {
    if (vm == null || world == null || continuation == null) return null
    val img = vm.image
    // Escaping (Consideration / Introspection..Retrospection) must take precedence over imports,
    // matching CastingVM.executeInner's dispatch order.
    if (img.escapeNext || img.parenCount > 0) return null
    // Fast path: this cast never defined any imports.
    val bound = img.getComponent(ImportsIota.COMPONENT)
    if (bound == null) {
        syncImportKeys(vm, emptyList())
        return null
    }
    if (img.getComponent(ImportsIota.RAW_COMPONENT) == true) {
        // Raw mode: imports are bypassed and patterns run their native action, so there is
        // nothing to mark -- clear the client's import-key set (per-stroke sync picks this
        // up immediately, and the keys come back once raw is toggled off).
        syncImportKeys(vm, emptyList())
        return null
    }
    syncImportKeys(vm, bound.imports.keys.map { importKeyString(it) })
    val funs = bound.imports[this.pattern] ?: return null

    val frameEvaluate: ContinuationFrame
    val newimg: CastingImage
    when {
        funs is ListIota -> {
            // evaluate the imported function body as a sub-spell
            frameEvaluate = FrameEvaluate(funs.list, true)
            newimg = img
        }

        !funs.executable() -> {
            // plain datum: push it onto the stack (empty sub-eval keeps the resolution shape)
            frameEvaluate = FrameEvaluate(TreeList.empty(), true)
            newimg = img.copy(stack = img.stack.appended(funs))
        }

        else -> {
            // single executable iota (e.g. another pattern): evaluate it
            frameEvaluate = FrameEvaluate(TreeList.from(listOf(funs)), true)
            newimg = img
        }
    }
    var newcont = continuation.pushFrame(FrameFinishEval)
    newcont = newcont.pushFrame(frameEvaluate)
    // Consume one op per fired import (same accounting as a normal ConstMediaAction), then enforce
    // the env op limit ourselves -- see the KDoc above for why hexmod's own check cannot reach here.
    val newimg2 = newimg.withUsedOp()
    if (newimg2.opsConsumed > vm.env.maxOpCount()) {
        return CastResult(
            cast = this,
            continuation = continuation,
            newData = null,
            sideEffects = listOf(
                OperatorSideEffect.DoMishap(
                    MishapEvalTooMuch(),
                    Mishap.Context(this.pattern, null)
                )
            ),
            resolutionType = ResolvedPatternType.ERRORED,
            sound = HexEvalSounds.MISHAP.get(),
        )
    }
    return CastResult(
        cast = this,
        continuation = newcont,
        newData = newimg2,
        sideEffects = listOf(),
        resolutionType = ResolvedPatternType.EVALUATED,
        sound = HexEvalSounds.NORMAL_EXECUTE.get()
    )
}

/**
 * Stable string key for one import binding key (start dir + angle signature), used both for
 * the S2C sync and, with the same encoding, by `MixinGuiSpellcasting` when it marks a stroke.
 */
fun importKeyString(pattern: HexPattern): String =
    "${pattern.orientation.name}:${pattern.signature.toAnglesString()}"

/** Tell the casting player which import keys are currently active (empty = none). */
private fun syncImportKeys(vm: CastingVM, keys: List<String>) {
    val player = vm.env.castingEntity as? ServerPlayer ?: return
    MsgSyncImportKeysS2C(keys).sendToPlayer(player)
}

/** Flood-fill search radius used by BlockAkashicRecord itself (mirrors its calls to AkashicFloodfiller). */
private const val AKASHIC_SEARCH_RANGE = 128

/**
 * All patterns currently stored in this Akashic Record's connected bookshelves.
 * Requires [pos] to be the record's own block position; walks the flood-fill region
 * (blocks implementing [AkashicFloodfiller]) and collects every occupied shelf.
 */
fun BlockAkashicRecord.getAllpatterns(world: ServerLevel, pos: BlockPos): List<PatternIota> =
    getMaps(world, pos).keys.map { PatternIota(it) }

/**
 * Every pattern -> iota mapping stored in this Akashic Record's connected bookshelves,
 * as a plain [Map] ready to be handed to e.g. [ImportsIota]. Empty shelves are skipped;
 * the search radius matches the record block's own flood-fill (128 blocks).
 */
fun BlockAkashicRecord.getMaps(world: ServerLevel, pos: BlockPos): Map<HexPattern, Iota> {
    val result = HashMap<HexPattern, Iota>()
    val seen = HashSet<BlockPos>()
    val todo = ArrayDeque<BlockPos>()
    todo.add(pos)
    seen.add(pos)
    while (todo.isNotEmpty() && result.size < ImportsIota.MAX_IMPORTS) {
        val here = todo.removeFirst()
        for (dir in Direction.values()) {
            val neighbor = here.relative(dir)
            if (neighbor.distSqr(pos) > (AKASHIC_SEARCH_RANGE * AKASHIC_SEARCH_RANGE).toDouble()) continue
            if (!seen.add(neighbor)) continue
            if (!world.isLoaded(neighbor)) continue
            val tile = world.getBlockEntity(neighbor)
            if (tile is BlockEntityAkashicBookshelf) {
                val pattern = tile.pattern
                val iota = tile.iota
                if (pattern != null && iota != null) {
                    result[pattern] = iota
                    if (result.size >= ImportsIota.MAX_IMPORTS) break
                }
            }
            if (world.getBlockState(neighbor).block is AkashicFloodfiller) {
                todo.add(neighbor)
            }
        }
    }
    return result
}

fun TrueNameProtection(env: CastingEnvironment, args:List<Iota>,){
    val caster = env.castingEntity as? Player ?: return
    val others = MishapOthersName.getTrueNameMishapFromArgs(env.world, args, caster)
    if(others != null) throw others
}

fun Iota.isTureName(caster: Player?):Boolean {
    return caster != null && MishapOthersName.getTrueNameMishapFromDatum(caster.level() as? ServerLevel ?: return false, this, caster) != null
}

@OptIn(ExperimentalTime::class)
fun raninbowWithSystem():Int{
    val now = Clock.System.now().toEpochMilliseconds()

    // 使用正弦波，周期约为 8 秒（4000ms * 2 = 8000ms）
    // 结果在 -1 到 1 之间，*0.5 + 0.5 映射到 0~1
    val hue = (kotlin.math.sin(now / 4000.0) * 0.5 + 0.5).toFloat()

    return Mth.hsvToRgb(hue, 1f, 1f)
}

