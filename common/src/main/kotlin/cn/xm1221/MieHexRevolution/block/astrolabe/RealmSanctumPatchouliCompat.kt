package cn.xm1221.MieHexRevolution.block.astrolabe

import at.petrak.hexcasting.common.lib.HexBlocks
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.Rotation
import net.minecraft.world.level.block.state.BlockState
import vazkii.patchouli.api.IMultiblock
import vazkii.patchouli.api.PatchouliAPI
import java.util.function.Predicate

/**
 * Isolated Patchouli [IMultiblock] integration for [RealmSanctumStructure].
 * Only loaded when `Platform.isModLoaded("patchouli")` is true.
 */
object RealmSanctumPatchouliCompat {

    @Volatile
    private var cachedMultiblock: IMultiblock? = null

    fun register(): IMultiblock = getOrRegister()

    fun getOrRegister(): IMultiblock {
        cachedMultiblock?.let { return it }
        val api = PatchouliAPI.get()
        api.getMultiblock(RealmSanctumStructure.MULTIBLOCK_ID)?.let { existing ->
            cachedMultiblock = existing
            return existing
        }

        val upperPylonDisplay: BlockState = Miehex_revolutionBlocks.REALM_PYLON.get()
            .defaultBlockState()
            .setValue(RealmPylonBlock.UPPER, true)

        val mb = api.makeMultiblock(
            RealmSanctumStructure.PATTERN,
            '0', api.looseBlockMatcher(Miehex_revolutionBlocks.REALM_ASTROLABE.get()),
            'A', api.looseBlockMatcher(Blocks.AMETHYST_BLOCK),
            'D', api.looseBlockMatcher(Blocks.POLISHED_DEEPSLATE),
            'S', api.looseBlockMatcher(HexBlocks.SLATE_BLOCK),
            'P', api.looseBlockMatcher(Miehex_revolutionBlocks.REALM_PYLON.get()),
            'U', api.predicateMatcher(
                upperPylonDisplay,
                Predicate<BlockState> { state -> state.`is`(Miehex_revolutionBlocks.REALM_PYLON.get()) },
            ),
            'K', api.looseBlockMatcher(HexBlocks.SCONCE),
            ' ', api.airMatcher(),
            '_', api.anyMatcher(),
        ).setSymmetrical(true)

        val registered = api.registerMultiblock(RealmSanctumStructure.MULTIBLOCK_ID, mb)
        cachedMultiblock = registered
        return registered
    }

    fun validate(level: Level, origin: BlockPos): RealmSanctumStructure.ValidationResult {
        val mb = getOrRegister()
        val results = mb.simulate(level, origin, Rotation.NONE, false).second
        var matched = 0
        var hasMissingAir = false
        var firstMissingName: Component? = null

        for (r in results) {
            val ch = r.character
            if (ch == '_' || ch == '0') continue
            if (ch == ' ') {
                if (!r.test(level, Rotation.NONE)) {
                    hasMissingAir = true
                    if (firstMissingName == null) {
                        firstMissingName = Component.translatable("miehex_revolution.astrolabe.part.clear_air")
                    }
                }
                continue
            }
            if (r.test(level, Rotation.NONE)) {
                matched++
            } else if (firstMissingName == null) {
                firstMissingName = r.stateMatcher.getDisplayedState(level.gameTime).block.name
            }
        }

        return RealmSanctumStructure.ValidationResult(
            isFormed = matched == RealmSanctumStructure.STRUCTURAL_TOTAL && !hasMissingAir,
            matchedStructuralCount = matched,
            totalStructuralCount = RealmSanctumStructure.STRUCTURAL_TOTAL,
            firstMissingName = firstMissingName,
        )
    }

    fun isVisualizing(): Boolean =
        PatchouliAPI.get().currentMultiblock?.id == RealmSanctumStructure.MULTIBLOCK_ID

    fun toggleVisualize(astrolabePos: BlockPos): Boolean {
        val api = PatchouliAPI.get()
        return if (isVisualizing()) {
            api.clearMultiblock()
            false
        } else {
            // Patchouli's DenseMultiblock view simulation applies (-viewOffX, -viewOffY + 1, -viewOffZ);
            // passing astrolabePos.below() aligns '0' (y = 0) with astrolabePos.
            api.showMultiblock(
                getOrRegister(),
                Component.translatable("miehex_revolution.page.idea_realm.sanctum_title"),
                astrolabePos.below(),
                Rotation.NONE,
            )
            true
        }
    }

    fun clearIfVisualizing() {
        if (isVisualizing()) {
            PatchouliAPI.get().clearMultiblock()
        }
    }
}
