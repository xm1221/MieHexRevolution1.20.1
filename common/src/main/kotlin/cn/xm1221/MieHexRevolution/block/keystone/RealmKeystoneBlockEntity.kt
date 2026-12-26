package cn.xm1221.MieHexRevolution.block.keystone

import at.petrak.hexcasting.api.misc.MediaConstants
import at.petrak.hexcasting.common.lib.HexItems
import at.petrak.hexcasting.xplat.IXplatAbstractions
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.astrolabe.RealmSanctumStructure
import cn.xm1221.MieHexRevolution.casting.actions.ideawork.RealmActionSupport
import cn.xm1221.MieHexRevolution.compat.cinematics.KaitianCinematicCompat
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.IdeaRealmRuntime
import cn.xm1221.MieHexRevolution.ideawork.RealmGateAnchor
import cn.xm1221.MieHexRevolution.ideawork.RealmItemHelpers
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.RealmPortalSupport
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.FiniteChunkMath
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseMap
import cn.xm1221.MieHexRevolution.ideawork.noise.NoisePaintLayer
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBiomeScale
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.ideawork.noise.SealedBiomeEntry
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.item.BiomeSpiritSpec
import cn.xm1221.MieHexRevolution.item.ChronoDialItem
import cn.xm1221.MieHexRevolution.item.InfiniteMatterItem
import cn.xm1221.MieHexRevolution.menu.RealmKeystoneMenu
import cn.xm1221.MieHexRevolution.networking.msg.MsgRealmTransitionS2C
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.dimension.AccessMode
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import dev.architectury.registry.menu.ExtendedMenuProvider
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.ResourceKey
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.ContainerHelper
import net.minecraft.world.Containers
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.entity.RelativeMovement
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.EnumMap
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class SealBiomeResult {
    ADDED,
    DUPLICATE,
    FULL,
    LOCKED,
}

enum class KeystonePhase(val lightLevel: Int) {
    CONFIGURING(7),
    INCUBATING(12),
    READY(15),
    OPENING(15),
    OPEN(15),
    ;

    companion object {
        fun fromName(name: String): KeystonePhase =
            entries.firstOrNull { it.name == name } ?: CONFIGURING
    }
}

/**
 * Unified World Keystone & Realm Sanctum multiblock controller.
 *
 * Works both standalone (via Hex spells, direct item feeding, hoppers, and Scrying Lens preview)
 * and as the central core of the 5×5×4 Realm Sanctum multiblock, which unlocks the interactive
 * Sanctum Console GUI, 2× incubation resonance, +2 max chunk radius cap, direct GUI
 * Genesis trigger, and grand celestial orrery / corner-spire conduit visuals.
 */
class RealmKeystoneBlockEntity(
    type: BlockEntityType<*>,
    pos: BlockPos,
    state: BlockState,
) : BlockEntity(type, pos, state), WorldlyContainer, ExtendedMenuProvider, RealmGateAnchor {

    private val items: NonNullList<ItemStack> = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY)
    private val spellChannels: EnumMap<NoiseChannel, NoiseMap> = EnumMap(NoiseChannel::class.java)
    private val spellExtraBiomes: MutableList<SealedBiomeEntry> = ArrayList()

    var blueprint: RealmBlueprint = RealmBlueprint()
        private set
    var targetRadius: Int = 0
        private set
    var builtRadius: Int = -1
        private set
    var linkedDimId: ResourceLocation? = null
        private set
    var ownerUuid: UUID? = null
        private set
    var phase: KeystonePhase = KeystonePhase.CONFIGURING
        private set
    var suppliedMaterials: LinkedHashMap<ResourceLocation, Int> = LinkedHashMap()
        private set
    var suppliedMedia: Long = 0L
        private set
    var incubationTicks: Int = 0
        private set
    var openingTicks: Int = 0
        private set
    var openingStartGameTime: Long = 0L
        private set
    var lastAbsorbGameTime: Long = 0L
        private set
    var lastAbsorbRgb: Int = 0x7CE8FF
        private set
    var seaLevelSetting: Int = RealmBlueprint.DEFAULT_SEA_LEVEL
        private set
    var skyPresetSetting: RealmSkyPreset? = null
        private set
    var biomeScaleSetting: RealmBiomeScale = RealmBiomeScale.NORMAL
        private set
    var dayCycleSetting: Long = RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS
        private set
    var customSkyColorsSetting: List<Int> = emptyList()
        private set
    var isStructureFormed: Boolean = false
        private set
    var matchedStructureCount: Int = 0
        private set
    var isReturnGate: Boolean = false
        private set
    var returnTargetDimId: ResourceLocation? = null
        private set
    var returnTargetPos: BlockPos? = null
        private set
    var returnGatePlaced: Boolean = false
        private set
    var isGatePublic: Boolean = false
        private set

    private var serverTickCounter: Int = 0
    private var noiseGenCounter: Int = 0

    private var cachedReqBlueprint: RealmBlueprint? = null
    private var cachedReqBuiltRadius: Int = Int.MIN_VALUE
    private var cachedReqTargetRadius: Int = Int.MIN_VALUE
    private var cachedReqConfig: Miehex_revolutionServerConfig.ServerConfig? = null
    private var cachedReqValue: RealmKeystoneCost.KeystoneRequirement? = null

    val isCreated: Boolean get() = !isReturnGate && builtRadius >= 0 && linkedDimId != null

    val isOpeningRift: Boolean get() = !isReturnGate && isCreated && phase == KeystonePhase.OPENING

    val hasOpenGate: Boolean get() = (isCreated && phase != KeystonePhase.OPENING) || (isReturnGate && returnTargetDimId != null)

    val hasVisibleRift: Boolean get() = hasOpenGate || isOpeningRift

    fun effectiveMaxChunkRadius(): Int {
        val base = Miehex_revolutionServerConfig.config.maxKeystoneChunkRadius.coerceIn(0, 8)
        return if (isStructureFormed) (base + SANCTUM_BONUS_RADIUS).coerceAtMost(8) else base
    }

    fun canPlayerModify(player: Player): Boolean {
        if (isReturnGate) return false
        val owner = ownerUuid ?: return true
        return player.uuid == owner || player.hasPermissions(2)
    }

    // === ExtendedMenuProvider ===

    override fun getDisplayName(): Component =
        if (isStructureFormed) {
            Component.translatable("miehex_revolution.keystone.ui.title_sanctum")
        } else {
            Component.translatable("block.miehex_revolution.realm_keystone")
        }

    override fun saveExtraData(buf: FriendlyByteBuf) {
        buf.writeBlockPos(worldPosition)
    }

    override fun createMenu(containerId: Int, playerInv: Inventory, player: Player): AbstractContainerMenu =
        RealmKeystoneMenu(containerId, playerInv, worldPosition)

    // === Structure Validation ===

    fun revalidateStructure(sync: Boolean = true): RealmSanctumStructure.ValidationResult {
        if (isReturnGate) {
            isStructureFormed = false
            matchedStructureCount = 0
            return RealmSanctumStructure.ValidationResult(false, 0, RealmSanctumStructure.STRUCTURAL_TOTAL, null)
        }
        val lvl = level
            ?: return RealmSanctumStructure.ValidationResult(
                isFormed = isStructureFormed,
                matchedStructuralCount = matchedStructureCount,
                totalStructuralCount = RealmSanctumStructure.STRUCTURAL_TOTAL,
                firstMissingName = null,
            )
        val result = RealmSanctumStructure.validate(lvl, worldPosition)
        var changed = (result.isFormed != isStructureFormed) || (result.matchedStructuralCount != matchedStructureCount)
        isStructureFormed = result.isFormed
        matchedStructureCount = result.matchedStructuralCount
        if (!isStructureFormed && phase != KeystonePhase.OPENING) {
            val maxAllowed = if (isCreated) {
                max(effectiveMaxChunkRadius(), builtRadius.coerceAtLeast(0))
            } else {
                effectiveMaxChunkRadius()
            }
            if (targetRadius > maxAllowed) {
                targetRadius = maxAllowed
                cachedReqValue = null
                changed = true
                if (isCreated && targetRadius <= builtRadius) {
                    phase = KeystonePhase.OPEN
                    incubationTicks = 0
                } else {
                    resetIncubationIfNeeded()
                }
            }
        }
        if (changed && sync) {
            markDirtyAndSync()
        }
        return result
    }

    // === Requirements & Progress ===

    fun currentRequirement(): RealmKeystoneCost.KeystoneRequirement {
        if (isReturnGate) {
            return EMPTY_REQUIREMENT
        }
        val cfg = Miehex_revolutionServerConfig.config
        val cached = cachedReqValue
        if (cached != null &&
            cachedReqBlueprint == blueprint &&
            cachedReqBuiltRadius == builtRadius &&
            cachedReqTargetRadius == targetRadius &&
            cachedReqConfig === cfg
        ) {
            return cached
        }
        val computed = RealmKeystoneCost.compute(blueprint, builtRadius, targetRadius, cfg)
        cachedReqBlueprint = blueprint
        cachedReqBuiltRadius = builtRadius
        cachedReqTargetRadius = targetRadius
        cachedReqConfig = cfg
        cachedReqValue = computed
        return computed
    }

    fun remainingMedia(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Long =
        (req.mediaCost - suppliedMedia).coerceAtLeast(0L)

    fun remainingFor(
        blockId: ResourceLocation,
        req: RealmKeystoneCost.KeystoneRequirement = currentRequirement(),
    ): Int {
        val needed = req.materials[blockId] ?: 0
        val have = suppliedMaterials[blockId] ?: 0
        return (needed - have).coerceAtLeast(0)
    }

    fun allRequirementsSatisfied(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Boolean {
        if (req.isEmpty) return false
        if (suppliedMedia < req.mediaCost) return false
        for ((id, needed) in req.materials) {
            if ((suppliedMaterials[id] ?: 0) < needed) return false
        }
        return true
    }

    fun materialProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (req.isEmpty) return if (isCreated) 1f else 0f
        val totalMat = req.materials.values.sum()
        if (totalMat <= 0) return 1f
        val suppliedMat = req.materials.entries.sumOf { (id, needed) ->
            min(suppliedMaterials[id] ?: 0, needed)
        }
        return (suppliedMat.toFloat() / totalMat.toFloat()).coerceIn(0f, 1f)
    }

    fun mediaProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (req.isEmpty) return if (isCreated) 1f else 0f
        if (req.mediaCost <= 0L) return 1f
        return (suppliedMedia.toDouble() / req.mediaCost.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun overallProgress(req: RealmKeystoneCost.KeystoneRequirement = currentRequirement()): Float {
        if (phase == KeystonePhase.READY || phase == KeystonePhase.OPENING || phase == KeystonePhase.OPEN) return 1f
        if (req.isEmpty) return if (isCreated) 1f else 0f
        val fill = materialProgress(req) * 0.65f + mediaProgress(req) * 0.35f
        return if (phase == KeystonePhase.INCUBATING) {
            val inc = (incubationTicks.toFloat() / req.incubationTicks.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
            0.75f + 0.25f * inc
        } else {
            fill * 0.75f
        }
    }

    fun primaryAccentRgb(): Int = RealmPortalSupport.primaryAccentRgb(blueprint)

    fun secondaryAccentRgb(): Int = RealmPortalSupport.secondaryAccentRgb(blueprint)

    // === Store-Only Supply Helpers ===

    fun restoreStoredMediaFromItem(media: Long) {
        if (media <= 0L || isReturnGate) return
        suppliedMedia = (suppliedMedia + media).coerceAtLeast(0L)
        markDirtyAndSync()
    }

    fun slottedBiomeCount(): Int = (SLOT_BIOME_START..SLOT_BIOME_END).count { !items[it].isEmpty }

    fun extraBiomeCount(): Int = spellExtraBiomes.size

    // === Blueprint Synchronization (Slots + Spell Route Unified) ===

    fun rebuildBlueprintFromSlots(@Suppress("UNUSED_PARAMETER") recipient: Player? = null) {
        if (isCreated || isReturnGate) return
        var bp = RealmBlueprint(
            seaLevel = seaLevelSetting,
            skyPreset = skyPresetSetting,
            biomeScale = biomeScaleSetting,
            dayCycleTicks = dayCycleSetting,
        )
        for (slot in SLOT_NOISE_START..SLOT_NOISE_END) {
            val channel = NoiseChannel.fromSlot(slot - SLOT_NOISE_START) ?: continue
            val effectiveMap = spellChannels[channel] ?: RealmItemHelpers.extractNoiseMap(items[slot])
            bp = bp.withChannel(channel, effectiveMap)
        }

        val skyColors = if (customSkyColorsSetting.isNotEmpty()) {
            customSkyColorsSetting
        } else {
            RealmItemHelpers.extractSkyColorsRgb(items[SLOT_SKY_COLOR])
        }
        bp = bp.withCustomSkyColors(skyColors)

        val registryAccess = level?.server?.registryAccess()
        for (slot in SLOT_BIOME_START..SLOT_BIOME_END) {
            val stack = items[slot]
            if (stack.isEmpty || stack.item !is BiomeSpiritItem) continue
            val raw = BiomeSpiritItem.readSpec(stack)
            val normalized = if (raw.mode == BiomeSpiritMode.BLANK) {
                raw.upgradeToCustom(registryAccess)
            } else {
                raw
            }
            bp = bp.withAutoAddedBiome(normalized)
        }

        for (extra in spellExtraBiomes) {
            val anchor = extra.climateAnchor
            bp = if (anchor != null) {
                bp.withClimateBiome(extra.spirit, anchor.first, anchor.second, anchor.third)
            } else {
                bp.withAutoAddedBiome(extra.spirit)
            }
        }

        blueprint = bp
        cachedReqValue = null
        resetIncubationIfNeeded()
        val req = currentRequirement()
        if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
            maybeStartIncubation(req)
        }
        markDirtyAndSync()
    }

    // === Spell & Interaction Mutators ===

    data class FeedResult(
        val consumedCount: Int,
        val mediaAdded: Long,
        val matchedBlockId: ResourceLocation? = null,
        val label: Component? = null,
        val instantReady: Boolean = false,
    ) {
        val accepted: Boolean get() = consumedCount > 0 || mediaAdded > 0L || instantReady
    }

    fun configureAsReturnGate(
        sourceDimId: ResourceLocation,
        sourcePos: BlockPos,
        realmDimId: ResourceLocation,
        bp: RealmBlueprint,
        owner: UUID?,
        radius: Int,
    ) {
        isReturnGate = true
        returnTargetDimId = sourceDimId
        returnTargetPos = sourcePos
        linkedDimId = realmDimId
        blueprint = bp
        ownerUuid = owner
        builtRadius = radius.coerceAtLeast(0)
        targetRadius = radius.coerceAtLeast(0)
        phase = KeystonePhase.OPEN
        suppliedMaterials.clear()
        suppliedMedia = 0L
        incubationTicks = 0
        openingTicks = 0
        cachedReqValue = null
        markDirtyAndSync()
    }

    @Suppress("UNUSED_PARAMETER")
    fun initializeOnPlace(owner: UUID?, worldSeed: Long, pos: BlockPos) {
        ownerUuid = owner
        revalidateStructure(sync = false)
        markDirtyAndSync()
    }

    fun canAcceptItem(stack: ItemStack): Boolean {
        if (isReturnGate || stack.isEmpty || phase != KeystonePhase.CONFIGURING) return false
        val req = currentRequirement()
        if (req.isEmpty) return false
        if (stack.item is InfiniteMatterItem) return true
        val needMedia = remainingMedia(req)
        if (needMedia > 0L) {
            if (RealmKeystoneCost.mediaValueOfItem(stack.item) > 0L) return true
            val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
            if (holder != null && holder.canProvide() && holder.media > 0L) return true
        }
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        return req.materials.any { (reqId, need) ->
            (suppliedMaterials[reqId] ?: 0) < need && RealmKeystoneCost.matchesRequirement(reqId, offeredId)
        }
    }

    /**
     * Predicate for direct world right-click feeding and one-click inventory deposit: accepts
     * Infinite Matter, raw amethyst media items, and required blocks, while intentionally skipping
     * reusable media containers (Phials / Batteries) so players never drain personal casting
     * reserves by mistake when right-clicking a Keystone or clicking Deposit.
     */
    fun canAcceptForQuickDeposit(stack: ItemStack): Boolean {
        if (isReturnGate || stack.isEmpty || phase != KeystonePhase.CONFIGURING) return false
        val req = currentRequirement()
        if (req.isEmpty) return false
        if (stack.item is InfiniteMatterItem) return true
        if (remainingMedia(req) > 0L && RealmKeystoneCost.mediaValueOfItem(stack.item) > 0L) return true
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        return req.materials.any { (reqId, need) ->
            (suppliedMaterials[reqId] ?: 0) < need && RealmKeystoneCost.matchesRequirement(reqId, offeredId)
        }
    }

    fun canDirectFeedInWorld(stack: ItemStack): Boolean = canAcceptForQuickDeposit(stack)

    fun canPlaceBiomeSpirit(stack: ItemStack): Boolean {
        if (isCreated || isReturnGate || stack.isEmpty || stack.item !is BiomeSpiritItem) return false
        if (blueprint.biomes.size >= RealmBlueprint.MAX_BIOMES) return false
        val raw = BiomeSpiritItem.readSpec(stack)
        val normalized = if (raw.mode == BiomeSpiritMode.BLANK) {
            raw.upgradeToCustom(level?.server?.registryAccess())
        } else {
            raw
        }
        return !blueprint.hasBiome(normalized)
    }

    fun bindNoiseChannel(slot: Int, map: NoiseMap?): Boolean {
        if (isCreated || isReturnGate) return false
        val channel = NoiseChannel.fromSlot(slot) ?: return false
        if (map == null) {
            spellChannels.remove(channel)
            val existingStack = items[SLOT_NOISE_START + slot]
            if (!existingStack.isEmpty) {
                items[SLOT_NOISE_START + slot] = ItemStack.EMPTY
                level?.let { lvl ->
                    if (!lvl.isClientSide) {
                        Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, existingStack)
                    }
                }
            }
        } else {
            spellChannels[channel] = map
        }
        rebuildBlueprintFromSlots()
        return true
    }

    fun imprintNoiseChannelFromGui(slot: Int, carried: ItemStack, player: ServerPlayer) {
        if (isCreated || isReturnGate) return
        val channel = NoiseChannel.fromSlot(slot) ?: return
        val map = RealmItemHelpers.extractNoiseMap(carried) ?: return
        spellChannels[channel] = map
        val legacyStack = items[SLOT_NOISE_START + slot]
        if (!legacyStack.isEmpty) {
            items[SLOT_NOISE_START + slot] = ItemStack.EMPTY
            if (!player.addItem(legacyStack) && !legacyStack.isEmpty) {
                level?.let { lvl ->
                    Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, legacyStack)
                }
            }
        }
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = primaryAccentRgb()
        level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.2f)
        rebuildBlueprintFromSlots()
    }

    fun clearNoiseChannelFromGui(slot: Int, player: ServerPlayer) {
        if (isCreated || isReturnGate) return
        val channel = NoiseChannel.fromSlot(slot) ?: return
        var changed = spellChannels.remove(channel) != null
        val legacyStack = items[SLOT_NOISE_START + slot]
        if (!legacyStack.isEmpty) {
            items[SLOT_NOISE_START + slot] = ItemStack.EMPTY
            if (!player.addItem(legacyStack) && !legacyStack.isEmpty) {
                level?.let { lvl ->
                    Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, legacyStack)
                }
            }
            changed = true
        }
        if (changed) {
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_STEP, SoundSource.BLOCKS, 0.7f, 0.9f)
            rebuildBlueprintFromSlots()
        }
    }

    fun paintNoiseChannelFromGui(
        slot: Int,
        gridSize: Int,
        minBlock: Int,
        spanBlocks: Int,
        deltas: ByteArray,
    ) {
        if (isCreated || isReturnGate) return
        val channel = NoiseChannel.fromSlot(slot) ?: return
        val baseMap = spellChannels[channel]
            ?: RealmItemHelpers.extractNoiseMap(items[SLOT_NOISE_START + slot])
            ?: blueprint.channels[channel]
            ?: return
        val r = targetRadius.coerceIn(0, effectiveMaxChunkRadius())
        val expectedMinBlock = -r * 16
        val expectedSpan = (2 * r + 1) * 16
        val nextLayer = if (deltas.isEmpty()) {
            null
        } else {
            if (gridSize != NoisePaintLayer.DEFAULT_GRID_SIZE) return
            if (deltas.size != gridSize * gridSize) return
            if (spanBlocks < 16 || spanBlocks > 512) return
            if (minBlock < -256 || minBlock > 0) return
            if (minBlock == expectedMinBlock && spanBlocks == expectedSpan) {
                NoisePaintLayer(gridSize, expectedMinBlock, expectedSpan, deltas.copyOf())
            } else {
                val src = NoisePaintLayer(gridSize, minBlock, spanBlocks, deltas)
                val resampled = ByteArray(gridSize * gridSize)
                for (gz in 0 until gridSize) {
                    val wz = expectedMinBlock + (gz.toDouble() / (gridSize - 1)) * expectedSpan
                    for (gx in 0 until gridSize) {
                        val wx = expectedMinBlock + (gx.toDouble() / (gridSize - 1)) * expectedSpan
                        val d = src.sampleDelta(wx, wz)
                        val b = ((d / NoisePaintLayer.MAX_DELTA) * 127.0).roundToInt().coerceIn(-127, 127)
                        resampled[gz * gridSize + gx] = b.toByte()
                    }
                }
                NoisePaintLayer(gridSize, expectedMinBlock, expectedSpan, resampled).takeIf { !it.isEmpty() }
            }
        }
        spellChannels[channel] = baseMap.boundToChannel(channel).withPaintLayer(nextLayer)
        rebuildBlueprintFromSlots()
    }

    fun generateNoiseChannelFromGui(slot: Int) {
        if (isCreated || isReturnGate) return
        val channel = NoiseChannel.fromSlot(slot) ?: return
        val worldSeed = level?.server?.overworld()?.seed ?: 0L
        val stepSalt = (++noiseGenCounter).toLong() * 0x9E3779B97F4A7C15UL.toLong()
        val chSalt = (slot.toLong() + 1L) * 0xBF58476D1CE4E5B9UL.toLong()
        val posSalt = worldPosition.asLong() * 0x94D049BB133111EBUL.toLong()
        val seed = worldSeed xor posSalt xor stepSalt xor chSalt xor (level?.gameTime ?: 0L)
        spellChannels[channel] = NoiseMap.create(seed).boundToChannel(channel)
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = primaryAccentRgb()
        level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.22f)
        rebuildBlueprintFromSlots()
    }

    fun toggleGateAccessFromGui(player: ServerPlayer) {
        if (!isCreated || isReturnGate || !canPlayerModify(player)) return
        val dimId = linkedDimId ?: return
        if (!IdeaWork.isInitialized()) return
        val dimService = IdeaWork.dimensionService()
        val handle = dimService.find(dimId) ?: return
        val nextMode = if (handle.access == AccessMode.PUBLIC) AccessMode.PRIVATE else AccessMode.PUBLIC
        val res = dimService.setAccess(dimId, nextMode)
        if (res.isSuccess || res.status == cn.xm1221.ideawork.api.dimension.DimensionOperationStatus.UNCHANGED) {
            isGatePublic = nextMode == AccessMode.PUBLIC
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.75f, if (isGatePublic) 1.25f else 0.92f)
            markDirtyAndSync()
        }
    }

    fun cycleNoiseWavelengthFromGui(slot: Int) {
        if (isCreated || isReturnGate) return
        val channel = NoiseChannel.fromSlot(slot) ?: return
        val baseMap = spellChannels[channel]
            ?: RealmItemHelpers.extractNoiseMap(items[SLOT_NOISE_START + slot])
            ?: blueprint.channels[channel]
            ?: return
        spellChannels[channel] = baseMap.boundToChannel(channel).cycleWavelengthFor(channel)
        level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.55f, 1.15f)
        rebuildBlueprintFromSlots()
    }

    fun imprintSkyColorFromGui(carried: ItemStack, player: ServerPlayer) {
        if (isCreated || isReturnGate) return
        val colors = RealmItemHelpers.extractSkyColorsRgb(carried)
        if (colors.isEmpty()) return
        customSkyColorsSetting = colors
        val legacyStack = items[SLOT_SKY_COLOR]
        if (!legacyStack.isEmpty) {
            items[SLOT_SKY_COLOR] = ItemStack.EMPTY
            if (!player.addItem(legacyStack) && !legacyStack.isEmpty) {
                level?.let { lvl ->
                    Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, legacyStack)
                }
            }
        }
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = colors.first()
        level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.3f)
        rebuildBlueprintFromSlots()
    }

    fun clearSkyColorFromGui(player: ServerPlayer) {
        if (isCreated || isReturnGate) return
        var changed = customSkyColorsSetting.isNotEmpty()
        customSkyColorsSetting = emptyList()
        val legacyStack = items[SLOT_SKY_COLOR]
        if (!legacyStack.isEmpty) {
            items[SLOT_SKY_COLOR] = ItemStack.EMPTY
            if (!player.addItem(legacyStack) && !legacyStack.isEmpty) {
                level?.let { lvl ->
                    Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, legacyStack)
                }
            }
            changed = true
        }
        if (changed) {
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_STEP, SoundSource.BLOCKS, 0.7f, 0.9f)
            rebuildBlueprintFromSlots()
        }
    }

    fun depositFromPlayerInventory(player: ServerPlayer) {
        if (isReturnGate || phase != KeystonePhase.CONFIGURING) return
        val req = currentRequirement()
        if (req.isEmpty) return

        val infiniteStack = player.inventory.items.firstOrNull { !it.isEmpty && it.item is InfiniteMatterItem }
            ?: player.inventory.offhand.firstOrNull { !it.isEmpty && it.item is InfiniteMatterItem }
            ?: player.containerMenu.carried.takeIf { !it.isEmpty && it.item is InfiniteMatterItem }
        if (infiniteStack != null) {
            offerMaterialStack(infiniteStack, consumeFromStack = false)
            return
        }

        val consume = !player.abilities.instabuild
        var anyAccepted = false
        for (list in listOf(player.inventory.items, player.inventory.offhand)) {
            for (i in 0 until list.size) {
                if (phase != KeystonePhase.CONFIGURING) break
                val stack = list[i]
                if (stack.isEmpty || !canAcceptForQuickDeposit(stack)) continue
                val res = offerMaterialStack(stack, consumeFromStack = consume)
                if (res.accepted) {
                    anyAccepted = true
                }
            }
        }
        if (anyAccepted) {
            player.inventory.setChanged()
            player.containerMenu.broadcastChanges()
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.8f, 1.15f)
        }
    }

    fun setTargetRadiusFromGui(radius: Int, @Suppress("UNUSED_PARAMETER") player: ServerPlayer) {
        if (isReturnGate || phase == KeystonePhase.OPENING) return
        val maxR = effectiveMaxChunkRadius()
        val clamped = radius.coerceIn(0, maxR)
        if (isCreated && clamped < builtRadius) return
        if (clamped == targetRadius) return

        targetRadius = clamped
        cachedReqValue = null
        if (isCreated && clamped > builtRadius && phase == KeystonePhase.OPEN) {
            phase = KeystonePhase.CONFIGURING
            incubationTicks = 0
            val req = currentRequirement()
            if (!req.isEmpty && allRequirementsSatisfied(req)) {
                maybeStartIncubation(req)
            }
        } else if (isCreated && clamped == builtRadius) {
            phase = KeystonePhase.OPEN
            incubationTicks = 0
        } else {
            resetIncubationIfNeeded()
            val req = currentRequirement()
            if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
                maybeStartIncubation(req)
            }
        }
        markDirtyAndSync()
    }

    fun setSeaLevelFromGui(sea: Int, @Suppress("UNUSED_PARAMETER") player: ServerPlayer) {
        if (isCreated || isReturnGate) return
        val clamped = sea.coerceIn(-64, 319)
        if (clamped == seaLevelSetting) return
        seaLevelSetting = clamped
        blueprint = blueprint.withSeaLevel(clamped)
        cachedReqValue = null
        resetIncubationIfNeeded()
        val req = currentRequirement()
        if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
            maybeStartIncubation(req)
        }
        markDirtyAndSync()
    }

    fun setSkyPresetFromGui(preset: RealmSkyPreset?) {
        if (isCreated || isReturnGate) return
        val updated = blueprint.withSkyPreset(preset)
        if (updated.skyPreset == blueprint.skyPreset && updated.dayCycleTicks == blueprint.dayCycleTicks) return
        skyPresetSetting = updated.skyPreset
        dayCycleSetting = updated.dayCycleTicks
        blueprint = updated
        markDirtyAndSync()
    }

    fun setBiomeScaleFromGui(scale: RealmBiomeScale) {
        if (isCreated || isReturnGate) return
        if (scale == biomeScaleSetting) return
        biomeScaleSetting = scale
        blueprint = blueprint.withBiomeScale(scale)
        cachedReqValue = null
        resetIncubationIfNeeded()
        val req = currentRequirement()
        if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
            maybeStartIncubation(req)
        }
        markDirtyAndSync()
    }

    fun setDayCycleFromGui(rawTicks: Long) {
        if (isCreated || isReturnGate) return
        val normalized = ChronoDialItem.normalizeCycleTicks(rawTicks)
        val updated = blueprint.withDayCycleTicks(normalized)
        if (updated.dayCycleTicks == blueprint.dayCycleTicks && updated.skyPreset == blueprint.skyPreset) return
        skyPresetSetting = updated.skyPreset
        dayCycleSetting = updated.dayCycleTicks
        blueprint = updated
        markDirtyAndSync()
    }

    fun imprintDayCycleFromGui(carried: ItemStack) {
        if (isCreated || isReturnGate || carried.isEmpty || carried.item !is ChronoDialItem) return
        val ticks = ChronoDialItem.getCycleTicks(carried)
        val updated = if (ticks > 0L) {
            blueprint.withSkyPreset(RealmSkyPreset.CYCLE).withDayCycleTicks(ticks)
        } else {
            blueprint.withDayCycleTicks(0L)
        }
        skyPresetSetting = updated.skyPreset
        dayCycleSetting = updated.dayCycleTicks
        blueprint = updated
        level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.25f)
        markDirtyAndSync()
    }

    fun configure(radius: Int?, seaLevel: Int?, skyPreset: RealmSkyPreset?) {
        if (isReturnGate || phase == KeystonePhase.OPENING) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
        }
        val maxR = effectiveMaxChunkRadius()
        if (radius != null) {
            val clamped = radius.coerceIn(0, maxR)
            if (isCreated && clamped < builtRadius) {
                throw MishapRealmOperation(MishapRealmOperation.Reason.INVALID_RADIUS, "$clamped < $builtRadius")
            }
            if (clamped != targetRadius) {
                targetRadius = clamped
                cachedReqValue = null
                if (isCreated && clamped > builtRadius && phase == KeystonePhase.OPEN) {
                    phase = KeystonePhase.CONFIGURING
                    incubationTicks = 0
                } else if (isCreated && clamped == builtRadius) {
                    phase = KeystonePhase.OPEN
                    incubationTicks = 0
                } else {
                    resetIncubationIfNeeded()
                }
            }
        }
        if (!isCreated) {
            if (seaLevel != null) {
                seaLevelSetting = seaLevel.coerceIn(-64, 319)
                blueprint = blueprint.withSeaLevel(seaLevelSetting)
            }
            if (skyPreset != null) {
                blueprint = blueprint.withSkyPreset(skyPreset)
                skyPresetSetting = blueprint.skyPreset
                dayCycleSetting = blueprint.dayCycleTicks
            }
            cachedReqValue = null
            resetIncubationIfNeeded()
        }
        markDirtyAndSync()
    }

    fun sealBiomeSpiritAuto(spec: BiomeSpiritSpec): SealBiomeResult {
        if (isCreated || isReturnGate) return SealBiomeResult.LOCKED
        val normalized = if (spec.mode == BiomeSpiritMode.BLANK) {
            spec.upgradeToCustom(level?.server?.registryAccess())
        } else {
            spec
        }
        if (blueprint.hasBiome(normalized)) {
            return SealBiomeResult.DUPLICATE
        }
        if (blueprint.biomes.size >= RealmBlueprint.MAX_BIOMES) {
            return SealBiomeResult.FULL
        }

        val emptySlot = (SLOT_BIOME_START..SLOT_BIOME_END).firstOrNull { items[it].isEmpty }
        if (emptySlot != null) {
            items[emptySlot] = BiomeSpiritItem.createStackFromSpec(normalized)
        } else {
            spellExtraBiomes.add(SealedBiomeEntry(normalized, null))
        }
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = normalized.resolveDisplayColors().skyRgb
        rebuildBlueprintFromSlots()
        return SealBiomeResult.ADDED
    }

    fun popLastBiomeSpirit(): BiomeSpiritSpec? {
        if (isCreated || isReturnGate) return null
        if (spellExtraBiomes.isNotEmpty()) {
            val removed = spellExtraBiomes.removeAt(spellExtraBiomes.lastIndex).spirit
            rebuildBlueprintFromSlots()
            return removed
        }
        for (slot in SLOT_BIOME_END downTo SLOT_BIOME_START) {
            val st = items[slot]
            if (!st.isEmpty && st.item is BiomeSpiritItem) {
                val spec = BiomeSpiritItem.readSpec(st)
                items[slot] = ItemStack.EMPTY
                rebuildBlueprintFromSlots()
                return spec
            }
        }
        return null
    }

    /** OP debug helper: fills all required materials & media and transitions to INCUBATING or READY. */
    fun debugFillRequirements(skipIncubation: Boolean): Boolean {
        if (isReturnGate) return false
        val req = currentRequirement()
        if (req.isEmpty && phase == KeystonePhase.OPEN) return false
        for ((id, needed) in req.materials) {
            if (needed > 0) suppliedMaterials[id] = needed
        }
        suppliedMedia = req.mediaCost
        if (skipIncubation) {
            incubationTicks = req.incubationTicks
            phase = KeystonePhase.READY
        } else {
            incubationTicks = 0
            phase = KeystonePhase.INCUBATING
        }
        markDirtyAndSync()
        return true
    }

    /** OP debug helper: clears all sealed biome spirits before realm genesis. */
    fun debugClearBiomes(): Boolean {
        if (isCreated || isReturnGate || blueprint.biomes.isEmpty()) return false
        for (slot in SLOT_BIOME_START..SLOT_BIOME_END) {
            items[slot] = ItemStack.EMPTY
        }
        spellExtraBiomes.clear()
        rebuildBlueprintFromSlots()
        return true
    }

    fun infuseMedia(amount: Long): Long {
        if (isReturnGate || amount <= 0L) return 0L
        val req = currentRequirement()
        if (req.isEmpty || phase == KeystonePhase.READY || phase == KeystonePhase.OPENING || phase == KeystonePhase.OPEN) {
            return 0L
        }
        val need = remainingMedia(req)
        if (need <= 0L) return 0L
        val accepted = min(amount, need)
        suppliedMedia += accepted
        lastAbsorbGameTime = level?.gameTime ?: 0L
        lastAbsorbRgb = 0xD2A0FF
        maybeStartIncubation(req)
        markDirtyAndSync()
        return accepted
    }

    fun offerMaterialStack(stack: ItemStack, consumeFromStack: Boolean = true): FeedResult {
        if (stack.isEmpty) return FeedResult(0, 0L)
        val req = currentRequirement()
        if (req.isEmpty || phase == KeystonePhase.READY || phase == KeystonePhase.OPENING || phase == KeystonePhase.OPEN) {
            return FeedResult(0, 0L)
        }

        // 0. Creative Infinite Matter: instantly fills all materials & media to required amounts and jumps to READY without being consumed.
        if (stack.item is InfiniteMatterItem) {
            for ((id, needed) in req.materials) {
                if (needed > 0) {
                    suppliedMaterials[id] = max(suppliedMaterials[id] ?: 0, needed)
                }
            }
            suppliedMedia = max(suppliedMedia, req.mediaCost)
            incubationTicks = req.incubationTicks
            phase = KeystonePhase.READY
            lastAbsorbGameTime = level?.gameTime ?: 0L
            lastAbsorbRgb = 0xFFE680
            level?.let { lvl ->
                lvl.playSound(null, worldPosition, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 1.25f)
                lvl.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.15f)
                runCatching {
                    IdeaWork.vfxService().play(
                        VfxCue.builder(
                            BuiltinVfxPresets.GENESIS_BLOOM,
                            lvl.dimension().location(),
                            Vec3.atCenterOf(worldPosition).add(0.0, 1.4, 0.0),
                        )
                            .radius(if (isStructureFormed) 6.0f else 5.0f)
                            .durationTicks(50)
                            .colorRgb(0xFFE680)
                            .build(),
                    )
                }
            }
            markDirtyAndSync()
            return FeedResult(0, 0L, label = stack.hoverName, instantReady = true)
        }

        // 1. Raw amethyst media items (dust / shard / charged amethyst)
        val mediaPerItem = RealmKeystoneCost.mediaValueOfItem(stack.item)
        if (mediaPerItem > 0L) {
            val needMedia = remainingMedia(req)
            if (needMedia > 0L) {
                val maxConsume = if (consumeFromStack) {
                    ((needMedia + mediaPerItem - 1L) / mediaPerItem).toInt().coerceAtMost(stack.count)
                } else {
                    ((needMedia + mediaPerItem - 1L) / mediaPerItem).toInt().coerceAtMost(64).coerceAtLeast(1)
                }
                val added = min(needMedia, maxConsume.toLong() * mediaPerItem)
                if (consumeFromStack) stack.shrink(maxConsume)
                suppliedMedia += added
                lastAbsorbGameTime = level?.gameTime ?: 0L
                lastAbsorbRgb = 0xD2A0FF
                maybeStartIncubation(req)
                markDirtyAndSync()
                return FeedResult(maxConsume, added, label = stack.hoverName)
            }
        }

        // 2. Reusable/container Hex Casting media holders (Phial, Battery, Idea Shard, etc.)
        val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
        if (holder != null && holder.canProvide() && holder.media > 0L) {
            val needMedia = remainingMedia(req)
            if (needMedia > 0L) {
                val drain = min(needMedia, holder.media)
                val actuallyWithdrawn = if (consumeFromStack) {
                    holder.withdrawMedia(drain, false)
                } else {
                    drain
                }
                if (actuallyWithdrawn > 0L) {
                    suppliedMedia += actuallyWithdrawn
                    lastAbsorbGameTime = level?.gameTime ?: 0L
                    lastAbsorbRgb = 0xD2A0FF
                    maybeStartIncubation(req)
                    markDirtyAndSync()
                    return FeedResult(0, actuallyWithdrawn, label = stack.hoverName)
                }
            }
        }

        // 3. Required surface / subsurface / base stone materials
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        var consumedTotal = 0
        var lastMatchedId: ResourceLocation? = null
        val itemLabel = stack.hoverName
        for ((requiredId, neededAmount) in req.materials) {
            if (consumeFromStack && stack.isEmpty) break
            val have = suppliedMaterials[requiredId] ?: 0
            val need = neededAmount - have
            if (need <= 0) continue
            if (!RealmKeystoneCost.matchesRequirement(requiredId, offeredId)) continue
            val take = if (consumeFromStack) min(need, stack.count) else min(need, stack.maxStackSize.coerceAtLeast(1))
            if (consumeFromStack) stack.shrink(take)
            suppliedMaterials[requiredId] = have + take
            consumedTotal += take
            lastMatchedId = requiredId
            lastAbsorbGameTime = level?.gameTime ?: 0L
            lastAbsorbRgb = primaryAccentRgb()
            if (!consumeFromStack) break
        }
        if (consumedTotal > 0) {
            maybeStartIncubation(req)
            markDirtyAndSync()
        }
        return FeedResult(consumedTotal, 0L, lastMatchedId, itemLabel)
    }

    private fun consumeFeederSlot() {
        val stack = items[SLOT_FEEDER]
        if (stack.isEmpty || phase != KeystonePhase.CONFIGURING) return
        val res = offerMaterialStack(stack, consumeFromStack = true)
        if (stack.isEmpty) {
            items[SLOT_FEEDER] = ItemStack.EMPTY
        }
        if (res.accepted) {
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.15f)
            markDirtyAndSync()
        }
    }

    private fun maybeStartIncubation(req: RealmKeystoneCost.KeystoneRequirement) {
        if (phase == KeystonePhase.CONFIGURING && allRequirementsSatisfied(req)) {
            phase = KeystonePhase.INCUBATING
            incubationTicks = 0
            level?.let { lvl ->
                lvl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 1.0f)
                runCatching {
                    IdeaWork.vfxService().play(
                        VfxCue.builder(
                            BuiltinVfxPresets.TERRA_PULSE,
                            lvl.dimension().location(),
                            Vec3.atCenterOf(worldPosition).add(0.0, 1.3, 0.0),
                        )
                            .radius(if (isStructureFormed) 5.5f else 4.5f)
                            .durationTicks(40)
                            .colorRgb(primaryAccentRgb())
                            .build(),
                    )
                }
            }
        }
    }

    private fun resetIncubationIfNeeded() {
        val req = currentRequirement()
        if (phase == KeystonePhase.READY || phase == KeystonePhase.INCUBATING) {
            if (!allRequirementsSatisfied(req)) {
                phase = if (isCreated && targetRadius <= builtRadius) KeystonePhase.OPEN else KeystonePhase.CONFIGURING
                incubationTicks = 0
            }
        }
    }

    fun performGenesis(
        server: MinecraftServer,
        casterUuid: UUID,
        palette: RealmPalette,
    ): RealmIota {
        val lvl = level ?: throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, "No level")
        if (isReturnGate) {
            throw MishapRealmOperation(MishapRealmOperation.Reason.KEYSTONE_LOCKED)
        }
        val prevTarget = targetRadius
        revalidateStructure(sync = true)
        if (targetRadius != prevTarget) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.INVALID_RADIUS,
                "$prevTarget > ${effectiveMaxChunkRadius()}",
            )
        }
        if ((phase == KeystonePhase.OPEN || phase == KeystonePhase.OPENING) && targetRadius <= builtRadius) {
            return buildRealmIota(server)
                ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
        }
        if (phase != KeystonePhase.READY) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.KEYSTONE_NOT_READY,
                phase.name.lowercase(),
            )
        }

        val req = currentRequirement()

        if (!isCreated) {
            val actualOwner = ownerUuid ?: casterUuid
            val outcome = RealmPortalSupport.createRealm(
                server = server,
                sourceLevel = lvl,
                sourcePos = worldPosition,
                actualOwner = actualOwner,
                idTag = "ks",
                targetRadius = targetRadius,
                blueprint = blueprint,
                palette = palette,
            )
            ownerUuid = outcome.ownerUuid
            linkedDimId = outcome.dimId
            builtRadius = outcome.builtRadius
            deductConsumedSupplies(req)
            incubationTicks = 0
            cachedReqValue = null
            if (blueprint.isVoid) {
                // Void realms only use at most the first Biome Spirit for sky/ambient tint;
                // return any extra unused Biome Spirits cleanly instead of destroying them!
                var consumedFirst = false
                for (slot in SLOT_BIOME_START..SLOT_BIOME_END) {
                    val stack = items[slot]
                    if (stack.isEmpty) continue
                    items[slot] = ItemStack.EMPTY
                    if (!consumedFirst) {
                        consumedFirst = true
                    } else {
                        Containers.dropItemStack(lvl, worldPosition.x + 0.5, worldPosition.y + 1.15, worldPosition.z + 0.5, stack)
                    }
                }
                for ((idx, extra) in spellExtraBiomes.withIndex()) {
                    if (!consumedFirst && idx == 0) {
                        consumedFirst = true
                    } else {
                        Containers.dropItemStack(
                            lvl,
                            worldPosition.x + 0.5,
                            worldPosition.y + 1.15,
                            worldPosition.z + 0.5,
                            BiomeSpiritItem.createStackFromSpec(extra.spirit),
                        )
                    }
                }
                spellExtraBiomes.clear()
                if (blueprint.biomes.size > 1) {
                    blueprint = blueprint.copy(biomes = blueprint.biomes.take(1))
                }
            } else {
                for (slot in SLOT_BIOME_START..SLOT_BIOME_END) {
                    items[slot] = ItemStack.EMPTY
                }
                spellExtraBiomes.clear()
            }
            phase = KeystonePhase.OPENING
            openingTicks = 0
            openingStartGameTime = lvl.gameTime
            returnGatePlaced = outcome.returnGatePlaced
            isGatePublic = false
            lvl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0f, 0.85f)
            if (lvl is ServerLevel) {
                val facing = if (blockState.hasProperty(RealmKeystoneBlock.FACING)) {
                    blockState.getValue(RealmKeystoneBlock.FACING)
                } else {
                    Direction.SOUTH
                }
                KaitianCinematicCompat.playKeystoneGenesis(
                    level = lvl,
                    keystonePos = worldPosition,
                    facing = facing,
                    casterUuid = casterUuid,
                    isSanctumFormed = isStructureFormed,
                    primaryRgb = primaryAccentRgb(),
                    secondaryRgb = secondaryAccentRgb(),
                )
            }
            markDirtyAndSync()
        } else {
            val dimId = linkedDimId!!
            val newRadius = RealmPortalSupport.expandExistingRealm(
                server = server,
                sourceLevel = lvl,
                sourcePos = worldPosition,
                dimId = dimId,
                oldRadius = builtRadius,
                targetRadius = targetRadius,
                blueprint = blueprint,
            )
            builtRadius = newRadius
            deductConsumedSupplies(req)
            incubationTicks = 0
            cachedReqValue = null
            phase = KeystonePhase.OPEN
            if (lvl is ServerLevel) {
                val facing = if (blockState.hasProperty(RealmKeystoneBlock.FACING)) {
                    blockState.getValue(RealmKeystoneBlock.FACING)
                } else {
                    Direction.SOUTH
                }
                KaitianCinematicCompat.playKeystoneExpand(
                    level = lvl,
                    keystonePos = worldPosition,
                    facing = facing,
                    casterUuid = casterUuid,
                    isSanctumFormed = isStructureFormed,
                    primaryRgb = primaryAccentRgb(),
                    secondaryRgb = secondaryAccentRgb(),
                )
            }
            markDirtyAndSync()
        }

        return buildRealmIota(server)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
    }

    private fun deductConsumedSupplies(req: RealmKeystoneCost.KeystoneRequirement) {
        suppliedMedia = (suppliedMedia - req.mediaCost).coerceAtLeast(0L)
        for ((id, needed) in req.materials) {
            if (needed <= 0) continue
            val rem = (suppliedMaterials[id] ?: 0) - needed
            if (rem > 0) {
                suppliedMaterials[id] = rem
            } else {
                suppliedMaterials.remove(id)
            }
        }
    }

    fun buildRealmIota(server: MinecraftServer): RealmIota? =
        RealmPortalSupport.buildRealmIota(server, linkedDimId, blueprint, ownerUuid, builtRadius)

    fun closeDestroyedRealmGate() {
        if (!isCreated || isReturnGate) return
        linkedDimId = null
        builtRadius = -1
        returnGatePlaced = false
        phase = KeystonePhase.CONFIGURING
        incubationTicks = 0
        openingTicks = 0
        openingStartGameTime = 0L
        cachedReqValue = null
        level?.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.75f, 0.85f)
        markDirtyAndSync()
    }

    fun teleportPlayerThroughGate(player: ServerPlayer, @Suppress("UNUSED_PARAMETER") fromWalkIn: Boolean = false): Boolean =
        teleportEntityThroughGate(player)

    fun teleportEntityThroughGate(entity: net.minecraft.world.entity.Entity): Boolean {
        if (!hasOpenGate) return false
        val server = entity.server ?: return false
        val now = server.tickCount.toLong()
        val isPlayer = entity is ServerPlayer
        if (!RealmPortalSupport.canTeleportNow(entity.uuid, now, isPlayer)) return false

        if (isReturnGate) {
            return teleportEntityReturn(entity, now)
        }

        val dimId = linkedDimId ?: return false
        if (IdeaWork.isInitialized() && IdeaWork.dimensionService().find(dimId) == null) {
            closeDestroyedRealmGate()
            return false
        }
        return RealmPortalSupport.teleportEntityIntoRealm(
            entity = entity,
            sourceLevel = level,
            sourcePos = worldPosition,
            dimId = dimId,
            blueprint = blueprint,
            ownerUuid = ownerUuid,
            builtRadius = builtRadius,
        ) {
            if (!returnGatePlaced) {
                returnGatePlaced = true
                markDirtyAndSync()
            }
        }
    }

    private fun teleportEntityReturn(entity: net.minecraft.world.entity.Entity, nowTick: Long): Boolean {
        val server = entity.server ?: return false
        val sourceDimId = returnTargetDimId
        val sourcePos = returnTargetPos
        val sourceLevel = sourceDimId?.let { dimId ->
            val key = ResourceKey.create(Registries.DIMENSION, dimId)
            var lvl = server.getLevel(key)
            if (lvl == null) {
                val dimService = IdeaWork.dimensionService()
                if (dimService.find(dimId) != null) {
                    dimService.mount(dimId)
                    lvl = server.getLevel(key)
                }
            }
            lvl
        }

        if (sourceLevel != null && sourcePos != null && sourceLevel.getBlockEntity(sourcePos) is RealmGateAnchor) {
            val (arrivalPos, arrivalYaw) = RealmPortalSupport.findArrivalOnSourceGate(sourceLevel, sourcePos)
            val destX = arrivalPos.x + 0.5
            val destY = arrivalPos.y.toDouble()
            val destZ = arrivalPos.z + 0.5
            if (entity is ServerPlayer) {
                RealmPortalSupport.recordTeleportCooldown(entity.uuid, nowTick)
                entity.teleportTo(
                    sourceLevel,
                    destX,
                    destY,
                    destZ,
                    emptySet<RelativeMovement>(),
                    arrivalYaw,
                    entity.xRot,
                )
                sourceLevel.playSound(null, arrivalPos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.85f, 1.05f)
                sourceLevel.playSound(null, arrivalPos, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 0.40f, 1.25f)
                MsgRealmTransitionS2C(primaryAccentRgb(), secondaryAccentRgb(), entering = false).sendToPlayer(entity)
                IdeaRealmRuntime.applyRealmTintIfInside(entity)
            } else {
                val moved = RealmPortalSupport.transferNonPlayerEntity(
                    entity, sourceLevel, destX, destY, destZ, arrivalYaw, nowTick,
                ) ?: return false
                moved.fallDistance = 0f
                sourceLevel.playSound(null, arrivalPos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 0.65f, 1.15f)
            }
            runCatching {
                IdeaWork.vfxService().play(
                    VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, sourceLevel.dimension().location(), Vec3.atCenterOf(arrivalPos))
                        .radius(2.2f)
                        .durationTicks(36)
                        .colorRgb(primaryAccentRgb())
                        .build(),
                )
            }
            return true
        }

        var destLevel = server.overworld()
        val overworldSpawn = destLevel.sharedSpawnPos
        var destPos = RealmActionSupport.surfaceAt(destLevel, overworldSpawn.x, overworldSpawn.z) ?: overworldSpawn

        if (entity is ServerPlayer) {
            val respawnLevel = server.getLevel(entity.respawnDimension)
            val respawnPos = entity.respawnPosition
            if (respawnLevel != null && respawnPos != null && respawnLevel.dimension() != entity.level().dimension()) {
                val found = Player.findRespawnPositionAndUseSpawnBlock(
                    respawnLevel,
                    respawnPos,
                    entity.respawnAngle,
                    entity.isRespawnForced,
                    true,
                )
                destLevel = respawnLevel
                destPos = if (found.isPresent) {
                    val vec = found.get()
                    BlockPos.containing(vec.x, vec.y, vec.z)
                } else {
                    RealmActionSupport.findSafeStandingNear(respawnLevel, respawnPos)
                }
            }

            RealmPortalSupport.recordTeleportCooldown(entity.uuid, nowTick)
            entity.teleportTo(
                destLevel,
                destPos.x + 0.5,
                destPos.y.toDouble(),
                destPos.z + 0.5,
                emptySet<RelativeMovement>(),
                entity.yRot,
                entity.xRot,
            )
            destLevel.playSound(null, destPos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 0.85f, 0.95f)
            destLevel.playSound(null, destPos, SoundEvents.PORTAL_TRIGGER, SoundSource.PLAYERS, 0.40f, 1.20f)
            MsgRealmTransitionS2C(primaryAccentRgb(), secondaryAccentRgb(), entering = false).sendToPlayer(entity)
            IdeaRealmRuntime.applyRealmTintIfInside(entity)
            entity.displayClientMessage(
                Component.translatable("miehex_revolution.keystone.return.fallback")
                    .withStyle(ChatFormatting.YELLOW),
                true,
            )
        } else {
            val moved = RealmPortalSupport.transferNonPlayerEntity(
                entity, destLevel, destPos.x + 0.5, destPos.y.toDouble(), destPos.z + 0.5, entity.yRot, nowTick,
            ) ?: return false
            moved.fallDistance = 0f
            destLevel.playSound(null, destPos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.NEUTRAL, 0.65f, 1.05f)
        }
        runCatching {
            IdeaWork.vfxService().play(
                VfxCue.builder(BuiltinVfxPresets.REALM_SHIMMER, destLevel.dimension().location(), Vec3.atCenterOf(destPos))
                    .radius(2.2f)
                    .durationTicks(36)
                    .colorRgb(primaryAccentRgb())
                    .build(),
            )
        }
        return true
    }

    fun sendCompactStatusActionbar(player: Player) {
        if (isReturnGate) {
            val destDim = returnTargetDimId?.toString() ?: "minecraft:overworld"
            val destPos = returnTargetPos
            val msg = if (destPos != null) {
                Component.translatable("miehex_revolution.keystone.return.target", destDim, destPos.x, destPos.y, destPos.z)
                    .withStyle(ChatFormatting.AQUA)
            } else {
                Component.translatable("miehex_revolution.keystone.return.header")
                    .withStyle(ChatFormatting.AQUA)
            }
            player.displayClientMessage(msg, true)
            return
        }
        val req = currentRequirement()
        val phaseComp = Component.translatable("miehex_revolution.keystone.phase.${phase.name.lowercase()}")
        val chunks = FiniteChunkMath.chunksForRadius(targetRadius)
        val pct = (overallProgress(req) * 100f).toInt().coerceIn(0, 100)
        val msg = Component.translatable(
            "miehex_revolution.keystone.status.compact",
            phaseComp,
            chunks,
            buildProgressBar(pct),
            pct,
        ).withStyle(
            when (phase) {
                KeystonePhase.READY -> ChatFormatting.GOLD
                KeystonePhase.INCUBATING -> ChatFormatting.YELLOW
                KeystonePhase.OPENING, KeystonePhase.OPEN -> ChatFormatting.AQUA
                KeystonePhase.CONFIGURING -> ChatFormatting.LIGHT_PURPLE
            },
        )
        player.displayClientMessage(msg, true)
    }

    private fun buildProgressBar(pct: Int): String {
        val filled = (pct / 10).coerceIn(0, 10)
        return "[" + "█".repeat(filled) + "░".repeat(10 - filled) + "]"
    }

    fun drainExtraUnSlottedBiomes(): List<BiomeSpiritSpec> {
        if (spellExtraBiomes.isEmpty()) return emptyList()
        val out = spellExtraBiomes.map { it.spirit }
        spellExtraBiomes.clear()
        return out
    }

    // === Tick ===

    fun serverTick(level: Level, pos: BlockPos, state: BlockState) {
        serverTickCounter++

        if (!isReturnGate && serverTickCounter % 20 == 0) {
            revalidateStructure(sync = true)
        }

        if (isCreated && !isReturnGate && serverTickCounter % 40 == 0 && IdeaWork.isInitialized()) {
            val dimId = linkedDimId
            val handle = dimId?.let { IdeaWork.dimensionService().find(it) }
            if (dimId != null && handle == null) {
                closeDestroyedRealmGate()
                return
            }
            if (handle != null) {
                val nowPublic = handle.access == AccessMode.PUBLIC
                if (nowPublic != isGatePublic) {
                    isGatePublic = nowPublic
                    markDirtyAndSync()
                }
            }
        }

        if (!items[SLOT_FEEDER].isEmpty && phase == KeystonePhase.CONFIGURING) {
            consumeFeederSlot()
        }

        val req = currentRequirement()

        if (!isReturnGate) {
            if (phase == KeystonePhase.CONFIGURING && !req.isEmpty && allRequirementsSatisfied(req)) {
                maybeStartIncubation(req)
                markDirtyAndSync()
            } else if (phase == KeystonePhase.INCUBATING) {
                if (req.isEmpty || !allRequirementsSatisfied(req)) {
                    phase = if (isCreated && targetRadius <= builtRadius) KeystonePhase.OPEN else KeystonePhase.CONFIGURING
                    incubationTicks = 0
                    markDirtyAndSync()
                } else {
                    incubationTicks += if (isStructureFormed) 2 else 1
                    if (incubationTicks >= req.incubationTicks) {
                        incubationTicks = req.incubationTicks
                        phase = KeystonePhase.READY
                        level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 1.25f)
                        level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.1f)
                        runCatching {
                            IdeaWork.vfxService().play(
                                VfxCue.builder(
                                    BuiltinVfxPresets.GENESIS_BLOOM,
                                    level.dimension().location(),
                                    Vec3.atCenterOf(pos).add(0.0, 1.4, 0.0),
                                )
                                    .radius(if (isStructureFormed) 6.0f else 5.0f)
                                    .durationTicks(50)
                                    .colorRgb(primaryAccentRgb())
                                    .build(),
                            )
                        }
                        markDirtyAndSync()
                    } else if (incubationTicks % 10 == 0) {
                        markDirtyAndSync()
                    }
                }
            } else if (phase == KeystonePhase.OPENING) {
                openingTicks++
                when (openingTicks) {
                    1 -> {
                        level.playSound(null, pos, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.75f, 0.82f)
                    }
                    16, 30 -> {
                        val pitch = if (openingTicks == 16) 0.86f else 1.14f
                        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.BLOCKS, 0.95f, pitch)
                    }
                    53 -> {
                        // Beat 2: crisp spatial glass fracture moment (t ≈ 0.38)
                        level.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 0.88f, 0.50f)
                        level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 0.90f, 0.80f)
                    }
                    78 -> {
                        // Beat 3: nebula curtain tearing apart (t ≈ 0.56)
                        level.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_DEPLETE.value(), SoundSource.BLOCKS, 0.85f, 0.60f)
                        level.playSound(null, pos, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 0.55f, 1.02f)
                    }
                    124 -> {
                        // Beat 4: calm crystalline settle (t ≈ 0.88)
                        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.85f, 1.22f)
                    }
                }
                if (openingTicks >= OPENING_DURATION_TICKS) {
                    openingTicks = OPENING_DURATION_TICKS
                    phase = KeystonePhase.OPEN
                    level.playSound(null, pos, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 0.75f, 1.12f)
                    markDirtyAndSync()
                } else if (openingTicks % 10 == 0) {
                    markDirtyAndSync()
                }
            }
        }

        if (hasOpenGate) {
            val server = level.server ?: return
            val gateBox = RealmPortalSupport.riftTriggerBox(pos, isStructureFormed)
            val now = server.tickCount.toLong()
            if (serverTickCounter % 20 == 0) {
                RealmPortalSupport.pruneStaleCooldowns(now)
            }
            val entities = level.getEntitiesOfClass(net.minecraft.world.entity.Entity::class.java, gateBox) { e ->
                e.isAlive && !e.isPassenger && e.canChangeDimensions()
            }
            for (entity in entities) {
                if (RealmPortalSupport.tickEntityDwell(entity, pos, now)) {
                    teleportEntityThroughGate(entity)
                }
            }
        }

        val desiredLight = phase.lightLevel
        if (state.hasProperty(RealmKeystoneBlock.LIGHT) && state.getValue(RealmKeystoneBlock.LIGHT) != desiredLight) {
            level.setBlock(pos, state.setValue(RealmKeystoneBlock.LIGHT, desiredLight), Block.UPDATE_ALL)
        }
    }

    // === WorldlyContainer (hopper inserts into slot 13 feeder) ===

    override fun getSlotsForFace(side: Direction): IntArray = intArrayOf(SLOT_FEEDER)

    override fun canPlaceItemThroughFace(index: Int, stack: ItemStack, dir: Direction?): Boolean =
        index == SLOT_FEEDER && canAcceptItem(stack)

    override fun canTakeItemThroughFace(index: Int, stack: ItemStack, dir: Direction): Boolean =
        index == SLOT_FEEDER && !stack.isEmpty && !canAcceptItem(stack)

    override fun canPlaceItem(index: Int, stack: ItemStack): Boolean = when (index) {
        in SLOT_NOISE_START..SLOT_NOISE_END -> false
        SLOT_SKY_COLOR -> false
        in SLOT_BIOME_START..SLOT_BIOME_END -> canPlaceBiomeSpirit(stack)
        SLOT_FEEDER -> canAcceptItem(stack)
        else -> false
    }

    override fun getContainerSize(): Int = SLOT_COUNT

    override fun isEmpty(): Boolean = items.all { it.isEmpty }

    override fun getItem(slot: Int): ItemStack =
        if (slot in 0 until SLOT_COUNT) items[slot] else ItemStack.EMPTY

    override fun removeItem(slot: Int, amount: Int): ItemStack {
        if (slot !in 0 until SLOT_COUNT || amount <= 0) return ItemStack.EMPTY
        val split = ContainerHelper.removeItem(items, slot, amount)
        if (!split.isEmpty) {
            onInventoryChanged(slot)
        }
        return split
    }

    override fun removeItemNoUpdate(slot: Int): ItemStack {
        if (slot !in 0 until SLOT_COUNT) return ItemStack.EMPTY
        return ContainerHelper.takeItem(items, slot)
    }

    override fun setItem(slot: Int, stack: ItemStack) {
        if (slot !in 0 until SLOT_COUNT) return
        items[slot] = stack
        val max = if (slot == SLOT_FEEDER) stack.maxStackSize else 1
        if (!stack.isEmpty && stack.count > max) {
            stack.count = max
        }
        onInventoryChanged(slot)
    }

    private fun onInventoryChanged(slot: Int) {
        if (level?.isClientSide == true) return
        if (slot == SLOT_FEEDER) {
            consumeFeederSlot()
            setChanged()
            return
        }
        if (!isCreated && !isReturnGate) {
            if (slot in SLOT_BIOME_START..SLOT_BIOME_END && items[slot].isEmpty && spellExtraBiomes.isNotEmpty()) {
                val promoted = spellExtraBiomes.removeAt(0)
                items[slot] = BiomeSpiritItem.createStackFromSpec(promoted.spirit)
            }
            rebuildBlueprintFromSlots()
        } else {
            markDirtyAndSync()
        }
    }

    override fun stillValid(player: Player): Boolean {
        if (isReturnGate || !canPlayerModify(player)) return false
        val lvl = level ?: return false
        if (lvl.getBlockEntity(worldPosition) !== this) return false
        return player.distanceToSqr(Vec3.atCenterOf(worldPosition)) <= 64.0
    }

    override fun clearContent() {
        items.clear()
        if (level?.isClientSide == true) return
        if (!isCreated && !isReturnGate) {
            rebuildBlueprintFromSlots()
        } else {
            markDirtyAndSync()
        }
    }

    // === NBT & Sync ===

    fun markDirtyAndSync() {
        setChanged()
        val lvl = level ?: return
        if (lvl.isClientSide) return
        val st = lvl.getBlockState(worldPosition)
        lvl.sendBlockUpdated(worldPosition, st, st, Block.UPDATE_CLIENTS)
    }

    override fun saveAdditional(tag: CompoundTag) {
        super.saveAdditional(tag)
        ContainerHelper.saveAllItems(tag, items)
        tag.put(KEY_BLUEPRINT, blueprint.toTag())
        tag.putInt(KEY_TARGET_RADIUS, targetRadius)
        tag.putInt(KEY_BUILT_RADIUS, builtRadius)
        linkedDimId?.let { tag.putString(KEY_DIM, it.toString()) }
        ownerUuid?.let { tag.putUUID(KEY_OWNER, it) }
        tag.putString(KEY_PHASE, phase.name)
        val matsTag = CompoundTag()
        for ((id, amount) in suppliedMaterials) {
            if (amount > 0) matsTag.putInt(id.toString(), amount)
        }
        tag.put(KEY_MATERIALS, matsTag)
        tag.putLong(KEY_MEDIA, suppliedMedia)
        tag.putInt(KEY_INCUBATION, incubationTicks)
        tag.putInt(KEY_OPENING_TICKS, openingTicks)
        tag.putLong(KEY_OPENING_START_TIME, openingStartGameTime)
        tag.putLong(KEY_ABSORB_TIME, lastAbsorbGameTime)
        tag.putInt(KEY_ABSORB_RGB, lastAbsorbRgb)
        tag.putInt(KEY_SEA_SETTING, seaLevelSetting)
        skyPresetSetting?.let { tag.putString(KEY_SKY_SETTING, it.key) }
        if (biomeScaleSetting != RealmBiomeScale.NORMAL) {
            tag.putString(KEY_BIOME_SCALE, biomeScaleSetting.key)
        }
        if (dayCycleSetting != RealmBlueprint.DEFAULT_DAY_CYCLE_TICKS) {
            tag.putLong(KEY_DAY_CYCLE, dayCycleSetting)
        }
        if (customSkyColorsSetting.isNotEmpty()) {
            tag.putIntArray(KEY_SKY_COLORS, customSkyColorsSetting.toIntArray())
        }
        tag.putBoolean(KEY_FORMED, isStructureFormed)
        tag.putInt(KEY_MATCHED_COUNT, matchedStructureCount)
        if (spellChannels.isNotEmpty()) {
            val scTag = CompoundTag()
            for ((ch, map) in spellChannels) {
                scTag.put(ch.key, map.toTag())
            }
            tag.put(KEY_SPELL_CHANNELS, scTag)
        }
        if (spellExtraBiomes.isNotEmpty()) {
            tag.put(KEY_EXTRA_BIOMES, ListTag().apply { spellExtraBiomes.forEach { add(it.toTag()) } })
        }
        if (isReturnGate) {
            tag.putBoolean(KEY_IS_RETURN_GATE, true)
        }
        returnTargetDimId?.let { tag.putString(KEY_RETURN_DIM, it.toString()) }
        returnTargetPos?.let { tag.putLong(KEY_RETURN_POS, it.asLong()) }
        if (returnGatePlaced) {
            tag.putBoolean(KEY_RETURN_GATE_PLACED, true)
        }
        if (isGatePublic) {
            tag.putBoolean(KEY_GATE_PUBLIC, true)
        }
    }

    override fun load(tag: CompoundTag) {
        super.load(tag)
        // Deserialize return-gate identity first so `isCreated` (`!isReturnGate && ...`) is valid throughout `load()`
        isReturnGate = tag.getBoolean(KEY_IS_RETURN_GATE)
        returnTargetDimId = if (tag.contains(KEY_RETURN_DIM)) ResourceLocation.tryParse(tag.getString(KEY_RETURN_DIM)) else null
        returnTargetPos = if (tag.contains(KEY_RETURN_POS)) BlockPos.of(tag.getLong(KEY_RETURN_POS)) else null
        returnGatePlaced = tag.getBoolean(KEY_RETURN_GATE_PLACED)
        isGatePublic = tag.getBoolean(KEY_GATE_PUBLIC)

        items.clear()
        ContainerHelper.loadAllItems(tag, items)
        if (tag.contains(KEY_PENDING, Tag.TAG_COMPOUND.toInt()) && items[SLOT_FEEDER].isEmpty) {
            items[SLOT_FEEDER] = ItemStack.of(tag.getCompound(KEY_PENDING))
        }
        if (tag.contains(KEY_BLUEPRINT, Tag.TAG_COMPOUND.toInt())) {
            val parsed = RealmBlueprint.fromTag(tag.getCompound(KEY_BLUEPRINT))
            if (parsed == null) {
                Miehex_revolution.LOGGER.warn(
                    "Failed to deserialize RealmBlueprint at {}; falling back to empty blueprint",
                    worldPosition,
                )
                blueprint = RealmBlueprint()
            } else {
                blueprint = parsed
            }
        }
        targetRadius = tag.getInt(KEY_TARGET_RADIUS).coerceIn(0, 8)
        builtRadius = if (tag.contains(KEY_BUILT_RADIUS)) tag.getInt(KEY_BUILT_RADIUS) else -1
        linkedDimId = if (tag.contains(KEY_DIM)) ResourceLocation.tryParse(tag.getString(KEY_DIM)) else null
        ownerUuid = if (tag.hasUUID(KEY_OWNER)) tag.getUUID(KEY_OWNER) else null
        phase = KeystonePhase.fromName(tag.getString(KEY_PHASE))
        suppliedMaterials = LinkedHashMap()
        if (tag.contains(KEY_MATERIALS, Tag.TAG_COMPOUND.toInt())) {
            val matsTag = tag.getCompound(KEY_MATERIALS)
            for (k in matsTag.allKeys) {
                val id = ResourceLocation.tryParse(k) ?: continue
                val amt = matsTag.getInt(k)
                if (amt > 0) suppliedMaterials[id] = amt
            }
        }
        suppliedMedia = tag.getLong(KEY_MEDIA).coerceAtLeast(0L)
        incubationTicks = tag.getInt(KEY_INCUBATION).coerceAtLeast(0)
        openingTicks = tag.getInt(KEY_OPENING_TICKS).coerceIn(0, OPENING_DURATION_TICKS)
        openingStartGameTime = tag.getLong(KEY_OPENING_START_TIME)
        lastAbsorbGameTime = tag.getLong(KEY_ABSORB_TIME)
        lastAbsorbRgb = if (tag.contains(KEY_ABSORB_RGB)) tag.getInt(KEY_ABSORB_RGB) else 0x7CE8FF
        seaLevelSetting = if (tag.contains(KEY_SEA_SETTING)) {
            tag.getInt(KEY_SEA_SETTING).coerceIn(-64, 319)
        } else {
            blueprint.seaLevel
        }
        skyPresetSetting = if (tag.contains(KEY_SKY_SETTING)) {
            RealmSkyPreset.fromKey(tag.getString(KEY_SKY_SETTING))
        } else {
            blueprint.skyPreset
        }
        biomeScaleSetting = if (tag.contains(KEY_BIOME_SCALE)) {
            RealmBiomeScale.fromKey(tag.getString(KEY_BIOME_SCALE)) ?: blueprint.biomeScale
        } else {
            blueprint.biomeScale
        }
        dayCycleSetting = if (tag.contains(KEY_DAY_CYCLE)) {
            ChronoDialItem.normalizeCycleTicks(tag.getLong(KEY_DAY_CYCLE))
        } else {
            blueprint.dayCycleTicks
        }
        customSkyColorsSetting = when {
            tag.contains(KEY_SKY_COLORS, Tag.TAG_INT_ARRAY.toInt()) -> tag.getIntArray(KEY_SKY_COLORS).toList()
            !items[SLOT_SKY_COLOR].isEmpty -> RealmItemHelpers.extractSkyColorsRgb(items[SLOT_SKY_COLOR])
            else -> blueprint.effectiveSkyColors()
        }
        isStructureFormed = tag.getBoolean(KEY_FORMED)
        matchedStructureCount = tag.getInt(KEY_MATCHED_COUNT).coerceIn(0, RealmSanctumStructure.STRUCTURAL_TOTAL)
        spellChannels.clear()
        if (tag.contains(KEY_SPELL_CHANNELS, Tag.TAG_COMPOUND.toInt())) {
            val scTag = tag.getCompound(KEY_SPELL_CHANNELS)
            for (ch in NoiseChannel.entries) {
                if (scTag.contains(ch.key, Tag.TAG_COMPOUND.toInt())) {
                    NoiseMap.fromTag(scTag.getCompound(ch.key))?.let { spellChannels[ch] = it }
                }
            }
        } else {
            for ((ch, map) in blueprint.channels) {
                spellChannels[ch] = map
            }
        }
        for (ch in NoiseChannel.entries) {
            if (!spellChannels.containsKey(ch) && !items[SLOT_NOISE_START + ch.slot].isEmpty) {
                RealmItemHelpers.extractNoiseMap(items[SLOT_NOISE_START + ch.slot])?.let { spellChannels[ch] = it }
            }
        }
        spellExtraBiomes.clear()
        if (tag.contains(KEY_EXTRA_BIOMES, Tag.TAG_LIST.toInt())) {
            val list = tag.getList(KEY_EXTRA_BIOMES, Tag.TAG_COMPOUND.toInt())
            for (i in 0 until list.size) {
                SealedBiomeEntry.fromTag(list.getCompound(i))?.let(spellExtraBiomes::add)
            }
        } else if (!isCreated && blueprint.biomes.isNotEmpty() && (SLOT_BIOME_START..SLOT_BIOME_END).all { items[it].isEmpty }) {
            spellExtraBiomes.addAll(blueprint.biomes)
        }
        cachedReqValue = null
    }

    override fun getUpdateTag(): CompoundTag = CompoundTag().also(::saveAdditional)

    override fun getUpdatePacket(): Packet<ClientGamePacketListener> =
        ClientboundBlockEntityDataPacket.create(this)

    companion object {
        const val SLOT_NOISE_START = 0
        const val SLOT_NOISE_END = 5
        const val SLOT_SKY_COLOR = 6
        const val SLOT_BIOME_START = 7
        const val SLOT_BIOME_END = 12
        const val SLOT_FEEDER = 13
        const val SLOT_COUNT = 14

        const val SANCTUM_BONUS_RADIUS = 2
        const val OPENING_DURATION_TICKS = 140

        const val KEY_ITEM_MEDIA = "StoredMedia"
        private const val KEY_BLUEPRINT = "blueprint"
        private const val KEY_TARGET_RADIUS = "targetRadius"
        private const val KEY_BUILT_RADIUS = "builtRadius"
        private const val KEY_DIM = "linkedDim"
        private const val KEY_OWNER = "owner"
        private const val KEY_PHASE = "phase"
        private const val KEY_MATERIALS = "materials"
        private const val KEY_MEDIA = "media"
        private const val KEY_INCUBATION = "incubation"
        private const val KEY_OPENING_TICKS = "openingTicks"
        private const val KEY_OPENING_START_TIME = "openingStartTime"
        private const val KEY_ABSORB_TIME = "absorbTime"
        private const val KEY_ABSORB_RGB = "absorbRgb"
        private const val KEY_SEA_SETTING = "seaSetting"
        private const val KEY_SKY_SETTING = "skySetting"
        private const val KEY_BIOME_SCALE = "biomeScale"
        private const val KEY_DAY_CYCLE = "dayCycleSetting"
        private const val KEY_SKY_COLORS = "skyColors"
        private const val KEY_FORMED = "formed"
        private const val KEY_MATCHED_COUNT = "matchedCount"
        private const val KEY_SPELL_CHANNELS = "spellChannels"
        private const val KEY_EXTRA_BIOMES = "extraBiomes"
        private const val KEY_PENDING = "pending"
        private const val KEY_IS_RETURN_GATE = "isReturnGate"
        private const val KEY_RETURN_DIM = "returnDim"
        private const val KEY_RETURN_POS = "returnPos"
        private const val KEY_RETURN_GATE_PLACED = "returnGatePlaced"
        private const val KEY_GATE_PUBLIC = "gatePublic"

        private val EMPTY_REQUIREMENT = RealmKeystoneCost.KeystoneRequirement(0, emptyMap(), 0L, 0)

        fun clearTeleportCooldowns() {
            RealmPortalSupport.clearTeleportCooldowns()
        }
    }
}
