package cn.xm1221.MieHexRevolution.client.ideawork

import at.petrak.hexcasting.api.client.ScryingLensOverlayRegistry
import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import com.mojang.datafixers.util.Pair
import net.minecraft.ChatFormatting
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * Registers the live Hex Casting Scrying Lens HUD overlay for [cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock].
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
                        KeystonePhase.OPEN -> ChatFormatting.AQUA
                    },
                )
            lines.add(
                Pair.of(
                    ItemStack(Miehex_revolutionBlocks.REALM_KEYSTONE.get()),
                    phaseComp.append(Component.literal(" · ${chunks} (${side}×${side})").withStyle(ChatFormatting.GRAY)),
                ),
            )

            // Noise Channels
            lines.add(
                Pair.of(
                    ItemStack(Items.FILLED_MAP),
                    Component.literal(be.blueprint.slotSummary()).withStyle(ChatFormatting.AQUA),
                ),
            )

            // Sealed Biomes
            if (be.blueprint.biomes.isNotEmpty()) {
                lines.add(
                    Pair.of(
                        ItemStack(Miehex_revolutionBlocks.BIOME_SPIRIT.get()),
                        Component.translatable("miehex_revolution.keystone.lens.biomes", be.blueprint.biomes.size)
                            .withStyle(ChatFormatting.GREEN),
                    ),
                )
            }

            if (!req.isEmpty) {
                val haveDust = be.suppliedMedia / MediaConstants.DUST_UNIT
                val needDust = req.mediaCost / MediaConstants.DUST_UNIT
                lines.add(
                    Pair.of(
                        ItemStack(HexItems.AMETHYST_DUST),
                        Component.literal("$haveDust / $needDust")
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
