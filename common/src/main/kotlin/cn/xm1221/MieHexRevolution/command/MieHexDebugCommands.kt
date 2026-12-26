package cn.xm1221.MieHexRevolution.command

import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlock
import cn.xm1221.MieHexRevolution.block.keystone.RealmKeystoneBlockEntity
import cn.xm1221.MieHexRevolution.compat.cinematics.KaitianCinematicCompat
import cn.xm1221.MieHexRevolution.ideawork.FiniteRealmExpander
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmSavedData
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.noise.WorldGenSettingsFilter
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.MieHexRevolution.registry.Miehex_revolutionBlocks
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.EvacuationPolicy
import com.mojang.brigadier.arguments.BoolArgumentType
import com.mojang.brigadier.arguments.IntegerArgumentType
import com.mojang.brigadier.arguments.StringArgumentType
import com.mojang.brigadier.builder.LiteralArgumentBuilder
import com.mojang.brigadier.suggestion.SuggestionProvider
import dev.architectury.event.events.common.CommandRegistrationEvent
import net.minecraft.Util
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.commands.arguments.ResourceLocationArgument
import net.minecraft.commands.arguments.coordinates.BlockPosArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtOps
import net.minecraft.network.chat.Component
import net.minecraft.resources.RegistryOps
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.levelgen.WorldGenSettings
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult

/**
 * OP-level debug commands (`/mhr`) for inspecting and testing
 * World Keystones, Idea Realms, ring expansion, and `WorldGenSettings` save serialization.
 */
object MieHexDebugCommands {
    private const val OP_LEVEL = 2
    private const val RAYCAST_DISTANCE = 12.0

    private val BIOME_SUGGESTIONS: SuggestionProvider<CommandSourceStack> =
        SuggestionProvider { ctx, builder ->
            val keys = ctx.source.server.registryAccess()
                .registryOrThrow(Registries.BIOME)
                .keySet()
                .map { it.toString() }
            SharedSuggestionProvider.suggest(keys, builder)
        }

    private val REALM_SUGGESTIONS: SuggestionProvider<CommandSourceStack> =
        SuggestionProvider { ctx, builder ->
            val savedIds = IdeaRealmSavedData.get(ctx.source.server).all().map { it.dimId.toString() }
            val runtimeIds = IdeaWork.dimensionService().list().map { it.id.toString() }
            SharedSuggestionProvider.suggest((savedIds + runtimeIds).distinct(), builder)
        }

    private val SKY_SUGGESTIONS: SuggestionProvider<CommandSourceStack> =
        SuggestionProvider { _, builder ->
            SharedSuggestionProvider.suggest(RealmSkyPreset.entries.map { it.key }, builder)
        }

    private val CINEMATIC_SCENES = listOf(
        "genesis",
        "sanctum",
        "first_entry",
        "first_entry_void",
        "expand",
        "expand_interior",
        "banish",
        "collapse",
    )

    private val CINEMATIC_SUGGESTIONS: SuggestionProvider<CommandSourceStack> =
        SuggestionProvider { _, builder ->
            SharedSuggestionProvider.suggest(CINEMATIC_SCENES, builder)
        }

    @Volatile
    private var initialized = false

    fun init() {
        if (initialized) return
        initialized = true
        CommandRegistrationEvent.EVENT.register { dispatcher, _, _ ->
            dispatcher.register(buildRoot("mhr"))
        }
    }

    private fun buildRoot(literal: String): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal(literal)
            .requires { it.hasPermission(OP_LEVEL) }
            .then(buildDirectGenesisSubtree())
            .then(buildKeystoneSubtree())
            .then(buildRealmSubtree())
            .then(buildCinematicSubtree())
            .then(
                Commands.literal("diag")
                    .executes { ctx -> execDiag(ctx.source) },
            )

    private fun buildDirectGenesisSubtree(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("genesis")
            .executes { ctx -> execDirectGenesis(ctx.source, radius = 0, biomeId = null, teleport = false) }
            .then(
                Commands.argument("radius", IntegerArgumentType.integer(0, 8))
                    .executes { ctx ->
                        execDirectGenesis(
                            ctx.source,
                            radius = IntegerArgumentType.getInteger(ctx, "radius"),
                            biomeId = null,
                            teleport = false,
                        )
                    }
                    .then(
                        Commands.argument("biome", ResourceLocationArgument.id())
                            .suggests(BIOME_SUGGESTIONS)
                            .executes { ctx ->
                                execDirectGenesis(
                                    ctx.source,
                                    radius = IntegerArgumentType.getInteger(ctx, "radius"),
                                    biomeId = ResourceLocationArgument.getId(ctx, "biome"),
                                    teleport = false,
                                )
                            }
                            .then(
                                Commands.argument("teleport", BoolArgumentType.bool())
                                    .executes { ctx ->
                                        execDirectGenesis(
                                            ctx.source,
                                            radius = IntegerArgumentType.getInteger(ctx, "radius"),
                                            biomeId = ResourceLocationArgument.getId(ctx, "biome"),
                                            teleport = BoolArgumentType.getBool(ctx, "teleport"),
                                        )
                                    },
                            ),
                    ),
            )

    private fun buildKeystoneSubtree(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("keystone")
            .then(
                Commands.literal("inspect")
                    .executes { ctx -> withKeystone(ctx.source, null, ::execInspectKeystone) }
                    .then(
                        Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes { ctx ->
                                withKeystone(
                                    ctx.source,
                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                    ::execInspectKeystone,
                                )
                            },
                    ),
            )
            .then(
                Commands.literal("fill")
                    .executes { ctx -> withKeystone(ctx.source, null) { s, p, be -> execFill(s, p, be, false) } }
                    .then(
                        Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes { ctx ->
                                withKeystone(
                                    ctx.source,
                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                ) { s, p, be -> execFill(s, p, be, false) }
                            },
                    ),
            )
            .then(
                Commands.literal("ready")
                    .executes { ctx -> withKeystone(ctx.source, null) { s, p, be -> execFill(s, p, be, true) } }
                    .then(
                        Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes { ctx ->
                                withKeystone(
                                    ctx.source,
                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                ) { s, p, be -> execFill(s, p, be, true) }
                            },
                    ),
            )
            .then(
                Commands.literal("genesis")
                    .executes { ctx -> withKeystone(ctx.source, null, ::execGenesis) }
                    .then(
                        Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes { ctx ->
                                withKeystone(
                                    ctx.source,
                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                    ::execGenesis,
                                )
                            },
                    ),
            )
            .then(
                Commands.literal("radius")
                    .then(
                        Commands.argument("radius", IntegerArgumentType.integer(0, 8))
                            .executes { ctx ->
                                val r = IntegerArgumentType.getInteger(ctx, "radius")
                                withKeystone(ctx.source, null) { s, p, be -> execConfigure(s, p, be, r, null, null) }
                            }
                            .then(
                                Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes { ctx ->
                                        val r = IntegerArgumentType.getInteger(ctx, "radius")
                                        withKeystone(
                                            ctx.source,
                                            BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                        ) { s, p, be -> execConfigure(s, p, be, r, null, null) }
                                    },
                            ),
                    ),
            )
            .then(
                Commands.literal("sea")
                    .then(
                        Commands.argument("seaLevel", IntegerArgumentType.integer(-64, 319))
                            .executes { ctx ->
                                val sea = IntegerArgumentType.getInteger(ctx, "seaLevel")
                                withKeystone(ctx.source, null) { s, p, be -> execConfigure(s, p, be, null, sea, null) }
                            }
                            .then(
                                Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes { ctx ->
                                        val sea = IntegerArgumentType.getInteger(ctx, "seaLevel")
                                        withKeystone(
                                            ctx.source,
                                            BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                        ) { s, p, be -> execConfigure(s, p, be, null, sea, null) }
                                    },
                            ),
                    ),
            )
            .then(
                Commands.literal("sky")
                    .then(
                        Commands.argument("preset", StringArgumentType.word())
                            .suggests(SKY_SUGGESTIONS)
                            .executes { ctx ->
                                val key = StringArgumentType.getString(ctx, "preset")
                                execSetSky(ctx.source, null, key)
                            }
                            .then(
                                Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes { ctx ->
                                        val key = StringArgumentType.getString(ctx, "preset")
                                        execSetSky(ctx.source, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), key)
                                    },
                            ),
                    ),
            )
            .then(
                Commands.literal("addbiome")
                    .then(
                        Commands.argument("biome", ResourceLocationArgument.id())
                            .suggests(BIOME_SUGGESTIONS)
                            .executes { ctx ->
                                val biomeId = ResourceLocationArgument.getId(ctx, "biome")
                                execAddBiome(ctx.source, null, biomeId)
                            }
                            .then(
                                Commands.argument("pos", BlockPosArgument.blockPos())
                                    .executes { ctx ->
                                        val biomeId = ResourceLocationArgument.getId(ctx, "biome")
                                        execAddBiome(ctx.source, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), biomeId)
                                    },
                            ),
                    ),
            )
            .then(
                Commands.literal("clearbiomes")
                    .executes { ctx -> withKeystone(ctx.source, null, ::execClearBiomes) }
                    .then(
                        Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes { ctx ->
                                withKeystone(
                                    ctx.source,
                                    BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                    ::execClearBiomes,
                                )
                            },
                    ),
            )

    private fun buildRealmSubtree(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("realm")
            .then(
                Commands.literal("list")
                    .executes { ctx -> execRealmList(ctx.source) },
            )
            .then(
                Commands.literal("tp")
                    .then(
                        Commands.argument("dim", ResourceLocationArgument.id())
                            .suggests(REALM_SUGGESTIONS)
                            .executes { ctx ->
                                execRealmTp(ctx.source, ResourceLocationArgument.getId(ctx, "dim"))
                            },
                    ),
            )
            .then(
                Commands.literal("expand")
                    .then(
                        Commands.argument("dim", ResourceLocationArgument.id())
                            .suggests(REALM_SUGGESTIONS)
                            .then(
                                Commands.argument("newRadius", IntegerArgumentType.integer(0, 16))
                                    .executes { ctx ->
                                        execRealmExpand(
                                            ctx.source,
                                            ResourceLocationArgument.getId(ctx, "dim"),
                                            IntegerArgumentType.getInteger(ctx, "newRadius"),
                                        )
                                    },
                            ),
                    ),
            )
            .then(
                Commands.literal("destroy")
                    .then(
                        Commands.argument("dim", ResourceLocationArgument.id())
                            .suggests(REALM_SUGGESTIONS)
                            .executes { ctx ->
                                execRealmDestroy(ctx.source, ResourceLocationArgument.getId(ctx, "dim"))
                            },
                    ),
            )

    private fun resolveKeystonePos(source: CommandSourceStack, explicitPos: BlockPos?): BlockPos? {
        if (explicitPos != null) return explicitPos
        val player = source.entity as? ServerPlayer ?: return null
        val eye = player.eyePosition
        val end = eye.add(player.lookAngle.scale(RAYCAST_DISTANCE))
        val hit = player.level().clip(
            ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player),
        )
        return if (hit.type == HitResult.Type.BLOCK && hit is BlockHitResult) hit.blockPos else null
    }

    private inline fun withKeystone(
        source: CommandSourceStack,
        explicitPos: BlockPos?,
        action: (CommandSourceStack, BlockPos, RealmKeystoneBlockEntity) -> Int,
    ): Int {
        val pos = resolveKeystonePos(source, explicitPos)
        if (pos == null) {
            source.sendFailure(Component.literal("[MHR] Look at a World Keystone within 12 blocks or pass <x y z>."))
            return 0
        }
        val be = source.level.getBlockEntity(pos) as? RealmKeystoneBlockEntity
        if (be == null) {
            source.sendFailure(Component.literal("[MHR] No World Keystone at ${pos.x}, ${pos.y}, ${pos.z}."))
            return 0
        }
        return try {
            action(source, pos, be)
        } catch (m: MishapRealmOperation) {
            source.sendFailure(Component.literal("[MHR] Keystone error (${m.reason}): ${m.detail}"))
            0
        }
    }

    private fun execInspectKeystone(
        source: CommandSourceStack,
        pos: BlockPos,
        be: RealmKeystoneBlockEntity,
    ): Int {
        val req = be.currentRequirement()
        val bp = be.blueprint
        val channels = NoiseChannel.entries.joinToString(" ") { ch ->
            val map = bp.channels[ch]
            if (map != null) "${ch.shortCode}(${map.stamps.size})" else "${ch.shortCode}(-)"
        }
        val biomes = if (bp.biomes.isEmpty()) {
            "none"
        } else {
            bp.biomes.joinToString(", ") { entry ->
                val s = entry.spirit
                val name = when (s.mode) {
                    BiomeSpiritMode.EXISTING -> s.existingBiomeId?.toString() ?: "existing?"
                    BiomeSpiritMode.CUSTOM -> "custom(${s.baseBiomeId ?: "plains"})"
                    BiomeSpiritMode.BLANK -> "blank"
                }
                val anchor = entry.climateAnchor?.let { (t, m, c) ->
                    String.format("@(%.2f,%.2f,%.2f)", t, m, c)
                } ?: "@fixed"
                "$name$anchor"
            }
        }
        val unmetMats = req.materials.entries.mapNotNull { (id, need) ->
            val have = be.suppliedMaterials[id] ?: 0
            if (have >= need) null else "${id.path}:$have/$need"
        }.ifEmpty { listOf("all satisfied") }.joinToString(", ")

        val linkInfo = if (be.isReturnGate) {
            "return -> ${be.returnTargetDimId} @ ${be.returnTargetPos?.toShortString()}"
        } else {
            "linked=${be.linkedDimId ?: "none"} (returnPlaced=${be.returnGatePlaced})"
        }
        val sideBuilt = if (be.builtRadius >= 0) "${be.builtRadius} (${FiniteChunkMath.chunksForRadius(be.builtRadius)}ch)" else "unbuilt"
        val sideTarget = "${be.targetRadius} (${FiniteChunkMath.chunksForRadius(be.targetRadius)}ch)"

        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] Keystone @ (${pos.x}, ${pos.y}, ${pos.z})\n" +
                        "  phase=${be.phase} returnGate=${be.isReturnGate} created=${be.isCreated}\n" +
                        "  radius: built=$sideBuilt -> target=$sideTarget (delta=${req.deltaChunks}ch)\n" +
                        "  $linkInfo\n" +
                        "  sky=${bp.skyPreset?.key ?: if (bp.isVoid) "void/twilight" else "day"} sea=${bp.seaLevel} void=${bp.isVoid}\n" +
                        "  channels: $channels\n" +
                        "  biomes(${bp.biomes.size}): $biomes\n" +
                        "  media=${be.suppliedMedia}/${req.mediaCost} | incubation=${be.incubationTicks}/${req.incubationTicks}\n" +
                        "  unmet mats: $unmetMats",
                )
            },
            false,
        )
        return 1
    }

    private fun execFill(
        source: CommandSourceStack,
        pos: BlockPos,
        be: RealmKeystoneBlockEntity,
        skipIncubation: Boolean,
    ): Int {
        if (!be.debugFillRequirements(skipIncubation)) {
            source.sendFailure(Component.literal("[MHR] Cannot fill keystone at ${pos.toShortString()} (return gate or already open without expansion)."))
            return 0
        }
        val stateLabel = if (skipIncubation) "READY" else "INCUBATING"
        source.sendSuccess(
            { Component.literal("[MHR] Filled keystone @ ${pos.toShortString()} -> $stateLabel.") },
            true,
        )
        return 1
    }

    private fun execGenesis(
        source: CommandSourceStack,
        pos: BlockPos,
        be: RealmKeystoneBlockEntity,
    ): Int {
        if (be.isReturnGate) {
            source.sendFailure(Component.literal("[MHR] Return gates cannot perform genesis."))
            return 0
        }
        if (be.phase != KeystonePhase.READY &&
            !(be.phase == KeystonePhase.OPEN && be.targetRadius <= be.builtRadius)
        ) {
            be.debugFillRequirements(skipIncubation = true)
        }
        val palette = RealmPalette.fromColorsAndSeed(be.primaryAccentRgb(), be.secondaryAccentRgb(), ItemStack.EMPTY)
        val casterUuid = source.player?.uuid ?: Util.NIL_UUID
        val iota = be.performGenesis(source.server, casterUuid, palette)
        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] Genesis completed @ ${pos.toShortString()}: dim=${iota.data.dimId}, radius=${be.builtRadius} (${FiniteChunkMath.chunksForRadius(be.builtRadius)} chunks).",
                )
            },
            true,
        )
        return 1
    }

    private fun execDirectGenesis(
        source: CommandSourceStack,
        radius: Int,
        biomeId: ResourceLocation?,
        teleport: Boolean,
    ): Int {
        if (biomeId != null) {
            val biomeRegistry = source.server.registryAccess().registryOrThrow(Registries.BIOME)
            if (!biomeRegistry.containsKey(biomeId)) {
                source.sendFailure(Component.literal("[MHR] Unknown biome '$biomeId'."))
                return 0
            }
        }
        val level = source.level
        val player = source.player
        val facing: Direction
        val pos: BlockPos
        if (player != null) {
            val forward = player.direction
            facing = forward.opposite
            val front = player.blockPosition().relative(forward, 2)
            pos = when {
                level.getBlockState(front).canBeReplaced() -> front
                level.getBlockState(front.above()).canBeReplaced() -> front.above()
                else -> player.blockPosition()
            }
        } else {
            facing = Direction.NORTH
            pos = BlockPos.containing(source.position)
        }

        val state = Miehex_revolutionBlocks.REALM_KEYSTONE.get()
            .defaultBlockState()
            .setValue(RealmKeystoneBlock.FACING, facing)
        level.setBlock(pos, state, Block.UPDATE_ALL)
        val be = level.getBlockEntity(pos) as? RealmKeystoneBlockEntity
        if (be == null) {
            source.sendFailure(Component.literal("[MHR] Failed to place World Keystone at ${pos.toShortString()}."))
            return 0
        }

        return try {
            be.initializeOnPlace(player?.uuid, level.seed, pos)
            if (be.blueprint.heightMap == null) {
                be.bindNoiseChannel(
                    NoiseChannel.HEIGHT.slot,
                    NoiseMap.create(level.seed xor pos.asLong()).withWavelength(96.0),
                )
            }
            if (radius > 0) {
                be.configure(radius, null, null)
            }
            if (biomeId != null) {
                be.sealBiomeSpiritAuto(BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = biomeId))
            }
            be.debugFillRequirements(skipIncubation = true)
            val palette = RealmPalette.fromColorsAndSeed(be.primaryAccentRgb(), be.secondaryAccentRgb(), ItemStack.EMPTY)
            val iota = be.performGenesis(source.server, player?.uuid ?: Util.NIL_UUID, palette)
            val tpStatus = if (teleport && player != null) {
                val tp = IdeaWork.dimensionService().teleportPlayer(iota.data.dimId, player, checkAcl = false)
                if (tp.isSuccess) " | teleported" else " | tp failed: ${tp.message}"
            } else {
                ""
            }
            val biomeLabel = biomeId?.toString() ?: "minecraft:the_void"
            source.sendSuccess(
                {
                    Component.literal(
                        "[MHR] Direct Genesis @ ${pos.toShortString()}: dim=${iota.data.dimId}, r=${be.builtRadius} (${FiniteChunkMath.chunksForRadius(be.builtRadius)}ch), biome=$biomeLabel$tpStatus",
                    )
                },
                true,
            )
            1
        } catch (m: MishapRealmOperation) {
            source.sendFailure(Component.literal("[MHR] Direct Genesis error (${m.reason}): ${m.detail}"))
            0
        }
    }

    private fun execConfigure(
        source: CommandSourceStack,
        pos: BlockPos,
        be: RealmKeystoneBlockEntity,
        radius: Int?,
        seaLevel: Int?,
        sky: RealmSkyPreset?,
    ): Int {
        be.configure(radius, seaLevel, sky)
        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] Configured keystone @ ${pos.toShortString()}: targetRadius=${be.targetRadius}, sea=${be.blueprint.seaLevel}, sky=${be.blueprint.skyPreset?.key ?: "default"}.",
                )
            },
            true,
        )
        return 1
    }

    private fun execSetSky(source: CommandSourceStack, explicitPos: BlockPos?, key: String): Int {
        val preset = RealmSkyPreset.fromKey(key.lowercase())
        if (preset == null) {
            source.sendFailure(
                Component.literal("[MHR] Unknown sky preset '$key'. Valid: ${RealmSkyPreset.entries.joinToString { it.key }}"),
            )
            return 0
        }
        return withKeystone(source, explicitPos) { s, p, be ->
            execConfigure(s, p, be, null, null, preset)
        }
    }

    private fun execAddBiome(
        source: CommandSourceStack,
        explicitPos: BlockPos?,
        biomeId: ResourceLocation,
    ): Int {
        val biomeRegistry = source.server.registryAccess().registryOrThrow(Registries.BIOME)
        if (!biomeRegistry.containsKey(biomeId)) {
            source.sendFailure(Component.literal("[MHR] Unknown biome '$biomeId'."))
            return 0
        }
        return withKeystone(source, explicitPos) { s, p, be ->
            val spec = BiomeSpiritSpec(mode = BiomeSpiritMode.EXISTING, existingBiomeId = biomeId)
            val result = be.sealBiomeSpiritAuto(spec)
            s.sendSuccess(
                { Component.literal("[MHR] sealBiomeSpiritAuto($biomeId) @ ${p.toShortString()} -> $result (total=${be.blueprint.biomes.size}).") },
                true,
            )
            if (result.name == "ADDED") 1 else 0
        }
    }

    private fun execClearBiomes(
        source: CommandSourceStack,
        pos: BlockPos,
        be: RealmKeystoneBlockEntity,
    ): Int {
        if (!be.debugClearBiomes()) {
            source.sendFailure(Component.literal("[MHR] Cannot clear biomes @ ${pos.toShortString()} (locked, empty, or return gate)."))
            return 0
        }
        source.sendSuccess(
            { Component.literal("[MHR] Cleared all sealed biomes @ ${pos.toShortString()}.") },
            true,
        )
        return 1
    }

    private fun execRealmList(source: CommandSourceStack): Int {
        val server = source.server
        val saved = IdeaRealmSavedData.get(server).all()
        val dimService = IdeaWork.dimensionService()
        val (terrainPending, decoratePending) = FiniteRealmExpander.pendingCounts()
        if (saved.isEmpty()) {
            source.sendSuccess(
                {
                    Component.literal(
                        "[MHR] No MieHexRevolution realms recorded. Expander queue: terrain=$terrainPending, decorate=$decoratePending.",
                    )
                },
                false,
            )
            return 1
        }
        val lines = saved.joinToString("\n") { meta ->
            val mounted = dimService.isMounted(meta.dimId)
            val bp = meta.blueprintTag?.let { RealmBlueprint.fromTag(it) }
            val biomes = bp?.biomes?.size ?: 0
            "  - ${meta.dimId} | r=${meta.chunkRadius} (${FiniteChunkMath.chunksForRadius(meta.chunkRadius)}ch) | mounted=$mounted | eph=${meta.ephemeral} | biomes=$biomes"
        }
        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] Realms (${saved.size}) | Expander queue: terrain=$terrainPending, decorate=$decoratePending\n$lines",
                )
            },
            false,
        )
        return 1
    }

    private fun execRealmTp(source: CommandSourceStack, dimId: ResourceLocation): Int {
        val player = source.player
        if (player == null) {
            source.sendFailure(Component.literal("[MHR] /mhr realm tp requires a player caller."))
            return 0
        }
        val dimService = IdeaWork.dimensionService()
        if (!dimService.isMounted(dimId)) {
            val mounted = dimService.mount(dimId)
            if (!mounted.isSuccess) {
                source.sendFailure(Component.literal("[MHR] Failed to mount $dimId: ${mounted.message}"))
                return 0
            }
        }
        val res = dimService.teleportPlayer(dimId, player, checkAcl = false)
        if (!res.isSuccess) {
            source.sendFailure(Component.literal("[MHR] Failed to teleport to $dimId: ${res.message}"))
            return 0
        }
        source.sendSuccess(
            { Component.literal("[MHR] Teleported ${player.scoreboardName} to $dimId @ ${res.value?.toShortString()}.") },
            true,
        )
        return 1
    }

    private fun execRealmExpand(
        source: CommandSourceStack,
        dimId: ResourceLocation,
        newRadius: Int,
    ): Int {
        val server = source.server
        val meta = IdeaRealmSavedData.get(server).get(dimId)
        if (meta == null) {
            source.sendFailure(Component.literal("[MHR] Realm '$dimId' not found in IdeaRealmSavedData."))
            return 0
        }
        if (newRadius <= meta.chunkRadius) {
            source.sendFailure(
                Component.literal("[MHR] newRadius ($newRadius) must be > current chunkRadius (${meta.chunkRadius})."),
            )
            return 0
        }
        val bp = meta.blueprintTag?.let { RealmBlueprint.fromTag(it) } ?: RealmBlueprint(voidMode = true)
        FiniteRealmExpander.expandRealm(server, dimId, meta.chunkRadius, newRadius, bp, meta.primaryRgb)
        val (terrainPending, decoratePending) = FiniteRealmExpander.pendingCounts()
        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] Queued ring expansion for $dimId: ${meta.chunkRadius} -> $newRadius (terrainQ=$terrainPending, decorateQ=$decoratePending).",
                )
            },
            true,
        )
        return 1
    }

    private fun execRealmDestroy(source: CommandSourceStack, dimId: ResourceLocation): Int {
        val server = source.server
        val res = IdeaWork.dimensionService().destroy(dimId, EvacuationPolicy.EVACUATE_TO_OVERWORLD)
        IdeaRealmSavedData.get(server).remove(dimId)
        if (!res.isSuccess && IdeaWork.dimensionService().isMounted(dimId)) {
            source.sendFailure(Component.literal("[MHR] Destroy $dimId failed: ${res.message}"))
            return 0
        }
        source.sendSuccess(
            { Component.literal("[MHR] Destroyed realm $dimId (${res.message}).") },
            true,
        )
        return 1
    }

    private fun buildCinematicSubtree(): LiteralArgumentBuilder<CommandSourceStack> =
        Commands.literal("cinematic")
            .then(
                Commands.argument("scene", StringArgumentType.word())
                    .suggests(CINEMATIC_SUGGESTIONS)
                    .executes { ctx ->
                        execCinematicPreview(ctx.source, StringArgumentType.getString(ctx, "scene"))
                    },
            )

    private fun execCinematicPreview(source: CommandSourceStack, scene: String): Int {
        val player = source.player
        if (player == null) {
            source.sendFailure(Component.literal("[MHR] /mhr cinematic requires a player caller."))
            return 0
        }
        if (scene.lowercase() !in CINEMATIC_SCENES) {
            source.sendFailure(
                Component.literal("[MHR] Unknown cinematic scene '$scene'. Valid: ${CINEMATIC_SCENES.joinToString()}"),
            )
            return 0
        }
        if (!dev.architectury.platform.Platform.isModLoaded(KaitianCinematicCompat.MOD_ID)) {
            source.sendFailure(
                Component.literal("[MHR] ImmersiveCinematics (${KaitianCinematicCompat.MOD_ID}) is not installed."),
            )
            return 0
        }
        val ok = KaitianCinematicCompat.playPreviewScene(player, scene)
        if (!ok) {
            source.sendFailure(Component.literal("[MHR] Failed to dispatch cinematic preview '$scene'."))
            return 0
        }
        source.sendSuccess(
            { Component.literal("[MHR] Playing Kaitian cinematic preview '$scene' for ${player.scoreboardName}.") },
            false,
        )
        return 1
    }

    private fun execDiag(source: CommandSourceStack): Int {
        val server = source.server
        val access = server.registryAccess()
        val stems = access.registryOrThrow(Registries.LEVEL_STEM)
        val excluded = ArrayList<String>()
        val kept = ArrayList<String>()
        for ((key, stem) in stems.entrySet()) {
            if (WorldGenSettingsFilter.shouldExclude(key, stem)) {
                excluded.add(key.location().toString())
            } else {
                kept.add(key.location().toString())
            }
        }

        val ops = RegistryOps.create(NbtOps.INSTANCE, access)
        val encoded = WorldGenSettings.encode(ops, server.worldData.worldGenOptions(), access)
        val err = encoded.error().orElse(null)
        val tag = encoded.result().orElse(null) as? CompoundTag
        val dimsKeys = if (tag != null && tag.contains("dimensions")) {
            tag.getCompound("dimensions").allKeys.sorted().joinToString(", ")
        } else {
            "<missing>"
        }
        val encodeSummary = if (err == null && tag != null) {
            "OK (dimensions=[$dimsKeys], hasSeed=${tag.contains("seed")})"
        } else {
            "FAILED (${err?.message() ?: "no tag"})"
        }

        source.sendSuccess(
            {
                Component.literal(
                    "[MHR] WorldGenSettings Diagnostics:\n" +
                        "  LEVEL_STEM total=${stems.size()} | kept(${kept.size})=$kept\n" +
                        "  excluded runtime stems(${excluded.size})=$excluded\n" +
                        "  WorldGenSettings.encode dry-run: $encodeSummary",
                )
            },
            false,
        )
        return if (err == null && tag != null) 1 else 0
    }
}
