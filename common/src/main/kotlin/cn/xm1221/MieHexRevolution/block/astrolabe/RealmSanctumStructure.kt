package cn.xm1221.MieHexRevolution.block.astrolabe

import at.petrak.hexcasting.common.lib.HexBlocks
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import dev.architectury.platform.Platform
import net.minecraft.core.BlockPos
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

/**
 * 5×5×4 Realm Sanctum multiblock centered on [cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock] (`'0'`):
 * - `'A'`: 4× `minecraft:amethyst_block` at `(±1, 0, 0)` / `(0, 0, ±1)`
 * - `'D'`: 8× `minecraft:polished_deepslate` at `(±1, 0, ±1)` and `(±2, 0, ±2)`
 * - `'S'`: 4× `hexcasting:slate_block` at `(±2, 0, 0)` / `(0, 0, ±2)`
 * - `'P'` / `'U'`: 8× `miehex_revolution:realm_pylon` (4× two-tall corner spires at `(±2, 1..2, ±2)`)
 * - `'K'`: 4× `hexcasting:amethyst_sconce` atop the corner spires at `(±2, 3, ±2)`
 * - `' '`: 3 clear air blocks above the World Keystone at `(0, 1..3, 0)`
 */
object RealmSanctumStructure {

    val MULTIBLOCK_ID: ResourceLocation = Miehex_revolution.id("realm_sanctum")

    /**
     * Dense Patchouli multiblock pattern: `PATTERN[0]` is top (`y = +3`),
     * `PATTERN[3]` is bottom (`y = 0`) with controller `'0'` at `(2, 0, 2)`.
     */
    val PATTERN: Array<Array<String>> = arrayOf(
        arrayOf("K___K", "_____", "__ __", "_____", "K___K"), // y = +3
        arrayOf("U___U", "_____", "__ __", "_____", "U___U"), // y = +2
        arrayOf("P___P", "_____", "__ __", "_____", "P___P"), // y = +1
        arrayOf("D_S_D", "_DAD_", "SA0AS", "_DAD_", "D_S_D"), // y = 0
    )

    const val STRUCTURAL_TOTAL: Int = 28

    val CORNER_CROWN_OFFSETS: List<BlockPos> = listOf(
        BlockPos(-2, 3, -2),
        BlockPos(-2, 3, 2),
        BlockPos(2, 3, -2),
        BlockPos(2, 3, 2),
    )

    data class ValidationResult(
        val isFormed: Boolean,
        val matchedStructuralCount: Int,
        val totalStructuralCount: Int,
        val firstMissingName: Component?,
    )

    fun registerPatchouliMultiblock() {
        if (Platform.isModLoaded("patchouli")) {
            RealmSanctumPatchouliCompat.register()
        }
    }

    fun validate(level: Level, origin: BlockPos): ValidationResult {
        if (Platform.isModLoaded("patchouli")) {
            return RealmSanctumPatchouliCompat.validate(level, origin)
        }
        return validateFallback(level, origin)
    }

    fun isClientVisualizing(): Boolean =
        Platform.isModLoaded("patchouli") && RealmSanctumPatchouliCompat.isVisualizing()

    fun toggleClientVisualize(keystonePos: BlockPos): Boolean {
        if (!Platform.isModLoaded("patchouli")) return false
        return RealmSanctumPatchouliCompat.toggleVisualize(keystonePos)
    }

    fun clearClientVisualizeIfActive() {
        if (Platform.isModLoaded("patchouli")) {
            RealmSanctumPatchouliCompat.clearIfVisualizing()
        }
    }

    private fun validateFallback(level: Level, origin: BlockPos): ValidationResult {
        var matched = 0
        var hasMissingAir = false
        var firstMissingName: Component? = null
        val maxY = PATTERN.size - 1
        for (layerIdx in PATTERN.indices) {
            val dy = maxY - layerIdx
            val rows = PATTERN[layerIdx]
            for (x in rows.indices) {
                val dx = x - 2
                val row = rows[x]
                for (z in row.indices) {
                    val dz = z - 2
                    val ch = row[z]
                    if (ch == '_' || ch == '0') continue
                    val state = level.getBlockState(origin.offset(dx, dy, dz))
                    if (ch == ' ') {
                        if (!state.isAir) {
                            hasMissingAir = true
                            if (firstMissingName == null) {
                                firstMissingName = Component.translatable("miehex_revolution.astrolabe.part.clear_air")
                            }
                        }
                        continue
                    }
                    val expectedBlock: Block = when (ch) {
                        'A' -> Blocks.AMETHYST_BLOCK
                        'D' -> Blocks.POLISHED_DEEPSLATE
                        'S' -> HexBlocks.SLATE_BLOCK
                        'P', 'U' -> Miehex_revolutionBlocks.REALM_PYLON.get()
                        'K' -> HexBlocks.SCONCE
                        else -> continue
                    }
                    if (state.`is`(expectedBlock)) {
                        matched++
                    } else if (firstMissingName == null) {
                        firstMissingName = expectedBlock.name
                    }
                }
            }
        }
        return ValidationResult(
            isFormed = matched == STRUCTURAL_TOTAL && !hasMissingAir,
            matchedStructuralCount = matched,
            totalStructuralCount = STRUCTURAL_TOTAL,
            firstMissingName = firstMissingName,
        )
    }
}
