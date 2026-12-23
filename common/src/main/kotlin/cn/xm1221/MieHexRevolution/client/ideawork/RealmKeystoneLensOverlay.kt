package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.api.client.ScryingLensOverlayRegistry
import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import com.mojang.datafixers.util.Pair
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * Registers the live Hex Casting Scrying Lens HUD overlay for the unified
 * [cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock] (both standalone & Sanctum multiblock).
 */
object RealmKeystoneLensOverlay {
    private var initialized = false

    fun register() {
        if (initialized) return
        initialized = true
        ScryingLensOverlayRegistry.addDisplayer(
            Miehex_revolutionBlocks.REALM_KEYSTONE.get(),
        ) { lines, _, pos, _, level, _ ->
            val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity ?: return@addDisplayer
            if (be.isReturnGate) {
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.REALM_KEYSTONE.get()),
                        Component.translatable("miehex_revolution.keystone.lens.return_gate")
                            .withStyle(ChatFormatting.AQUA, ChatFormatting.BOLD),
                    ),
                )
                val destDim = be.returnTargetDimId?.toString() ?: "minecraft:overworld"
                val destPos = be.returnTargetPos
                if (destPos != null) {
                    lines.add(
                        Pair.of(
                            ItemStack(Items.ENDER_PEARL),
                            Component.translatable(
                                "miehex_revolution.keystone.lens.return_target",
                                destDim,
                                destPos.x,
                                destPos.y,
                                destPos.z,
                            ).withStyle(ChatFormatting.GRAY),
                        ),
                    )
                }
                return@addDisplayer
            }

            // Sanctum multiblock status line (when formed or partially built)
            if (be.isStructureFormed) {
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.REALM_PYLON.get()),
                        Component.translatable("miehex_revolution.keystone.lens.sanctum_formed")
                            .withStyle(ChatFormatting.GOLD),
                    ),
                )
            } else if (be.matchedStructureCount > 0) {
                val validation = RealmSanctumStructure.validate(level, pos)
                val partComp = validation.firstMissingName ?: Component.empty()
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.REALM_PYLON.get()),
                        Component.translatable(
                            "miehex_revolution.astrolabe.incomplete",
                            validation.matchedStructuralCount,
                            validation.totalStructuralCount,
                            partComp,
                        ).withStyle(ChatFormatting.YELLOW),
                    ),
                )
            }

            val req = be.currentRequirement()
            val side = 2 * be.targetRadius + 1
            val chunks = FiniteChunkMath.chunksForRadius(be.targetRadius)

            // Phase + Scale
            val phaseComp = Component.translatable("miehex_revolution.keystone.phase.${be.phase.name.lowercase()}")
                .withStyle(
                    when (be.phase) {
                        KeystonePhase.CONFIGURING -> ChatFormatting.YELLOW
                        KeystonePhase.INCUBATING -> ChatFormatting.GOLD
                        KeystonePhase.READY -> ChatFormatting.GREEN
                        KeystonePhase.OPENING, KeystonePhase.OPEN -> ChatFormatting.AQUA
                    },
                )
            lines.add(
                Pair.of(
                    ItemStack(Miehex_revolutionBlocks.REALM_KEYSTONE.get()),
                    phaseComp.append(Component.literal(" · ").withStyle(ChatFormatting.DARK_GRAY))
                        .append(
                            Component.translatable("miehex_revolution.astrolabe.ui.radius_val", chunks, side, side)
                                .withStyle(ChatFormatting.GRAY),
                        ),
                ),
            )

            // Bound Noise Channels (localized Chinese semantic names, no H/T/M/C/E/W!)
            lines.add(
                Pair.of(
                    ItemStack(Items.FILLED_MAP),
                    RealmChannelGlyphs.boundSummaryComponent(be.blueprint).copy().withStyle(ChatFormatting.AQUA),
                ),
            )

            // Sealed Biomes (pure biome names without redundant "群系精魄（...）" wrapper)
            if (be.blueprint.biomes.isEmpty()) {
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.BIOME_SPIRIT.get()),
                        Component.translatable("miehex_revolution.keystone.lens.biomes_default")
                            .withStyle(ChatFormatting.GRAY),
                    ),
                )
            } else {
                val joined = Component.empty()
                be.blueprint.biomes.take(3).forEachIndexed { idx, entry ->
                    if (idx > 0) joined.append(Component.literal(", ").withStyle(ChatFormatting.DARK_GRAY))
                    joined.append(BiomeSpiritItem.pureBiomeName(entry.spirit))
                }
                if (be.blueprint.biomes.size > 3) {
                    joined.append(Component.literal(" +${be.blueprint.biomes.size - 3}").withStyle(ChatFormatting.GRAY))
                }
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.BIOME_SPIRIT.get()),
                        Component.translatable("miehex_revolution.keystone.lens.biomes_named", be.blueprint.biomes.size, joined)
                            .withStyle(ChatFormatting.GREEN),
                    ),
                )
            }

            // Custom Sky Pigment color(s)
            val skyCols = be.blueprint.effectiveSkyColors()
            if (skyCols.isNotEmpty()) {
                val skyText = if (skyCols.size > 1) {
                    val hexList = skyCols.joinToString(" → ") { String.format("#%06X", it and 0xFFFFFF) }
                    Component.translatable("miehex_revolution.keystone.tip.sky_multi", hexList)
                } else {
                    Component.translatable("miehex_revolution.astrolabe.tip.sky_rgb", String.format("#%06X", skyCols[0] and 0xFFFFFF))
                }
                lines.add(
                    Pair.of(
                        ItemStack(Items.CYAN_DYE),
                        skyText.withStyle(ChatFormatting.LIGHT_PURPLE),
                    ),
                )
            }

            if (!req.isEmpty) {
                val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
                val needDust = req.mediaCost / MediaConstants.DUST_UNIT
                lines.add(
                    Pair.of(
                        ItemStack(HexItems.AMETHYST_DUST),
                        Component.translatable("miehex_revolution.keystone.ui.media_dust", haveDust, needDust)
                            .withStyle(if (be.suppliedMedia >= req.mediaCost) ChatFormatting.GREEN else ChatFormatting.LIGHT_PURPLE),
                    ),
                )

                val missing = req.materials.entries
                    .mapNotNull { (id, needed) ->
                        val have = be.suppliedMaterials[id] ?: 0
                        if (have >= needed) null else Triple(id, have, needed)
                    }
                    .take(4)

                for ((blockId, have, needed) in missing) {
                    val block = BuiltInRegistries.BLOCK.getOptional(blockId).orElse(null)
                    val icon = if (block != null) ItemStack(block) else ItemStack(Items.STONE)
                    val name = block?.name ?: Component.literal(blockId.path)
                    lines.add(
                        Pair.of(
                            icon,
                            name.copy().append(Component.literal(" $have/$needed")).withStyle(ChatFormatting.GRAY),
                        ),
                    )
                }
            }

            when (be.phase) {
                KeystonePhase.INCUBATING -> {
                    val pct = ((be.incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1)) * 100f)
                        .toInt().coerceIn(0, 100)
                    lines.add(
                        Pair.of(
                            ItemStack(HexItems.CHARGED_AMETHYST),
                            Component.translatable("miehex_revolution.keystone.lens.incubating", pct)
                                .withStyle(ChatFormatting.GOLD),
                        ),
                    )
                }
                KeystonePhase.READY -> {
                    lines.add(
                        Pair.of(
                            ItemStack(Items.NETHER_STAR),
                            Component.translatable("miehex_revolution.keystone.lens.ready")
                                .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD),
                        ),
                    )
                }
                KeystonePhase.OPENING -> {
                    val openPct = ((be.openingTicks.toFloat() / RealmKeystoneBlockEntity.OPENING_DURATION_TICKS) * 100f)
                        .toInt().coerceIn(0, 100)
                    lines.add(
                        Pair.of(
                            ItemStack(Items.ENDER_EYE),
                            Component.translatable("miehex_revolution.keystone.ui.btn_opening", openPct)
                                .withStyle(ChatFormatting.AQUA),
                        ),
                    )
                }
                KeystonePhase.OPEN -> {
                    lines.add(
                        Pair.of(
                            ItemStack(Items.ENDER_PEARL),
                            Component.translatable("miehex_revolution.keystone.lens.open")
                                .withStyle(ChatFormatting.AQUA),
                        ),
                    )
                }
                KeystonePhase.CONFIGURING -> {}
            }
        }
    }
}
