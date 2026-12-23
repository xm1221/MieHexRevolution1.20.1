package cn.xm1221.MieHexRevolution.block.astrolabe

import at.petrak.hexcasting.xplat.IXplatAbstractions
import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.api.casting.iota.RealmIota
import cn.xm1221.MieHexRevolution.api.casting.mishap.MishapRealmOperation
import cn.xm1221.MieHexRevolution.block.keystone.KeystonePhase
import cn.xm1221.MieHexRevolution.config.Miehex_revolutionServerConfig
import cn.xm1221.MieHexRevolution.ideawork.RealmGateAnchor
import cn.xm1221.MieHexRevolution.ideawork.RealmItemHelpers
import cn.xm1221.MieHexRevolution.ideawork.RealmPalette
import cn.xm1221.MieHexRevolution.ideawork.RealmPortalSupport
import cn.xm1221.MieHexRevolution.ideawork.keystone.RealmKeystoneCost
import cn.xm1221.MieHexRevolution.ideawork.noise.NoiseChannel
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmBlueprint
import cn.xm1221.MieHexRevolution.ideawork.noise.RealmSkyPreset
import cn.xm1221.MieHexRevolution.item.BiomeSpiritItem
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMode
import cn.xm1221.MieHexRevolution.menu.RealmAstrolabeMenu
import cn.xm1221.ideawork.IdeaWork
import cn.xm1221.ideawork.api.vfx.BuiltinVfxPresets
import cn.xm1221.ideawork.api.vfx.VfxCue
import dev.architectury.registry.menu.ExtendedMenuProvider
import net.minecraft.ChatFormatting
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.NonNullList
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.Tag
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientGamePacketListener
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.ContainerHelper
import net.minecraft.world.WorldlyContainer
import net.minecraft.world.entity.player.Inventory
import net.minecraft.world.entity.player.Player
import net.minecraft.world.inventory.AbstractContainerMenu
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.entity.BlockEntity
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.UUID
import kotlin.math.min

/**
 * BlockEntity backing [RealmAstrolabeBlock]: manages the 14-slot configuration inventory
 * (6 noise map focuses, 1 sky dye/pigment, 6 biome spirits, 1 material/media feeder),
 * multiblock formation state, proportional material/media ledger, incubation, and open rift portal.
 */
class RealmAstrolabeBlockEntity(
    type: BlockEntityType<*>,
    pos: BlockPos,
    state: BlockState,
) : BlockEntity(type, pos, state), WorldlyContainer, ExtendedMenuProvider, RealmGateAnchor {

    private val items: NonNullList<ItemStack> = NonNullList.withSize(SLOT_COUNT, ItemStack.EMPTY)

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
    var seaLevelSetting: Int = RealmBlueprint.DEFAULT_SEA_LEVEL
        private set
    var skyPresetSetting: RealmSkyPreset? = null
        private set
    var isStructureFormed: Boolean = false
        private set
    var matchedStructureCount: Int = 0
        private set
    var returnGatePlaced: Boolean = false
        private set

    private var serverTickCounter: Int = 0
    private var cachedReqBlueprint: RealmBlueprint? = null
    private var cachedReqBuiltRadius: Int = Int.MIN_VALUE
    private var cachedReqTargetRadius: Int = Int.MIN_VALUE
    private var cachedReqConfig: Miehex_revolutionServerConfig.ServerConfig? = null
    private var cachedReqValue: RealmKeystoneCost.KeystoneRequirement? = null

    val isCreated: Boolean get() = builtRadius >= 0 && linkedDimId != null

    val hasOpenGate: Boolean get() = isCreated

    // === ExtendedMenuProvider ===

    override fun getDisplayName(): Component =
        Component.translatable("block.miehex_revolution.realm_astrolabe")

    override fun saveExtraData(buf: FriendlyByteBuf) {
        buf.writeBlockPos(worldPosition)
    }

    override fun createMenu(containerId: Int, playerInv: Inventory, player: Player): AbstractContainerMenu =
        RealmAstrolabeMenu(containerId, playerInv, worldPosition)

    // === Lifecycle & Structure ===

    fun initializeOnPlace(owner: UUID?) {
        ownerUuid = owner
        revalidateStructure(sync = false)
        markDirtyAndSync()
    }

    fun revalidateStructure(sync: Boolean = true): RealmSanctumStructure.ValidationResult {
        val lvl = level
            ?: return RealmSanctumStructure.ValidationResult(
                isFormed = isStructureFormed,
                matchedStructuralCount = matchedStructureCount,
                totalStructuralCount = RealmSanctumStructure.STRUCTURAL_TOTAL,
                firstMissingName = null,
            )
        val result = RealmSanctumStructure.validate(lvl, worldPosition)
        val changed = (result.isFormed != isStructureFormed) || (result.matchedStructuralCount != matchedStructureCount)
        isStructureFormed = result.isFormed
        matchedStructureCount = result.matchedStructuralCount
        if (changed && sync) {
            markDirtyAndSync()
        }
        return result
    }

    // === Requirements & Progress ===

    fun currentRequirement(): RealmKeystoneCost.KeystoneRequirement {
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
        if (phase == KeystonePhase.READY || phase == KeystonePhase.OPEN) return 1f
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

    // === Blueprint Synchronization & GUI Mutators ===

    fun rebuildBlueprintFromSlots() {
        if (isCreated) return
        var bp = RealmBlueprint(
            seaLevel = seaLevelSetting,
            skyPreset = skyPresetSetting,
        )
        for (slot in SLOT_NOISE_START..SLOT_NOISE_END) {
            val channel = NoiseChannel.fromSlot(slot - SLOT_NOISE_START) ?: continue
            val map = RealmItemHelpers.extractNoiseMap(items[slot])
            bp = bp.withChannel(channel, map)
        }
        bp = bp.withCustomSkyRgb(RealmItemHelpers.extractSkyColorRgb(items[SLOT_SKY_COLOR]))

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

        blueprint = bp
        resetIncubationIfNeeded()
        markDirtyAndSync()
    }

    fun setTargetRadius(radius: Int) {
        val maxR = Miehex_revolutionServerConfig.config.maxKeystoneChunkRadius.coerceIn(0, 8)
        val clamped = radius.coerceIn(0, maxR)
        if (isCreated && clamped < builtRadius) return
        if (clamped == targetRadius) return

        targetRadius = clamped
        if (isCreated && clamped > builtRadius && phase == KeystonePhase.OPEN) {
            phase = KeystonePhase.CONFIGURING
            incubationTicks = 0
            suppliedMaterials.clear()
            suppliedMedia = 0L
        } else if (isCreated && clamped == builtRadius) {
            phase = KeystonePhase.OPEN
            incubationTicks = 0
            suppliedMaterials.clear()
            suppliedMedia = 0L
        } else {
            resetIncubationIfNeeded()
        }
        markDirtyAndSync()
    }

    fun setSeaLevel(sea: Int) {
        if (isCreated) return
        val clamped = sea.coerceIn(-64, 319)
        if (clamped == seaLevelSetting) return
        seaLevelSetting = clamped
        blueprint = blueprint.withSeaLevel(clamped)
        resetIncubationIfNeeded()
        markDirtyAndSync()
    }

    fun setSkyPreset(preset: RealmSkyPreset?) {
        if (isCreated) return
        if (preset == skyPresetSetting) return
        skyPresetSetting = preset
        blueprint = blueprint.withSkyPreset(preset)
        markDirtyAndSync()
    }

    fun canAcceptFeedItem(stack: ItemStack): Boolean {
        if (stack.isEmpty || phase != KeystonePhase.CONFIGURING) return false
        val req = currentRequirement()
        if (req.isEmpty) return false
        if (remainingMedia(req) > 0L) {
            if (RealmKeystoneCost.mediaValueOfItem(stack.item) > 0L) return true
            val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
            if (holder != null && holder.canProvide() && holder.media > 0L) return true
        }
        val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
        return req.materials.any { (reqId, need) ->
            (suppliedMaterials[reqId] ?: 0) < need && RealmKeystoneCost.matchesRequirement(reqId, offeredId)
        }
    }

    private fun consumeFeederSlot() {
        val stack = items[SLOT_FEEDER]
        if (stack.isEmpty || phase != KeystonePhase.CONFIGURING) return
        val req = currentRequirement()
        if (req.isEmpty) return

        var changed = false
        val mediaPerItem = RealmKeystoneCost.mediaValueOfItem(stack.item)
        if (mediaPerItem > 0L) {
            val needMedia = remainingMedia(req)
            if (needMedia > 0L) {
                val maxConsume = ((needMedia + mediaPerItem - 1L) / mediaPerItem)
                    .toInt()
                    .coerceAtMost(stack.count)
                val added = min(needMedia, maxConsume.toLong() * mediaPerItem)
                if (maxConsume > 0 && added > 0L) {
                    stack.shrink(maxConsume)
                    suppliedMedia += added
                    changed = true
                }
            }
        }

        if (!changed && !stack.isEmpty) {
            val holder = runCatching { IXplatAbstractions.INSTANCE.findMediaHolder(stack) }.getOrNull()
            if (holder != null && holder.canProvide() && holder.media > 0L) {
                val needMedia = remainingMedia(req)
                if (needMedia > 0L) {
                    val withdrawn = holder.withdrawMedia(min(needMedia, holder.media), false)
                    if (withdrawn > 0L) {
                        suppliedMedia += withdrawn
                        changed = true
                    }
                }
            }
        }

        if (!stack.isEmpty) {
            val offeredId = BuiltInRegistries.ITEM.getKey(stack.item)
            for ((requiredId, neededAmount) in req.materials) {
                if (stack.isEmpty) break
                val have = suppliedMaterials[requiredId] ?: 0
                val need = neededAmount - have
                if (need <= 0) continue
                if (!RealmKeystoneCost.matchesRequirement(requiredId, offeredId)) continue
                val take = min(need, stack.count)
                if (take > 0) {
                    stack.shrink(take)
                    suppliedMaterials[requiredId] = have + take
                    changed = true
                }
            }
        }

        if (stack.isEmpty) {
            items[SLOT_FEEDER] = ItemStack.EMPTY
        }
        if (changed) {
            level?.playSound(null, worldPosition, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.7f, 1.15f)
            maybeStartIncubation(req)
            markDirtyAndSync()
        }
    }

    private fun maybeStartIncubation(req: RealmKeystoneCost.KeystoneRequirement) {
        if (!isStructureFormed) return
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
                            Vec3.atCenterOf(worldPosition).add(0.0, 1.4, 0.0),
                        )
                            .radius(5.0f)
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

    fun triggerGenesisFromGui(player: ServerPlayer): Boolean {
        val server = player.server ?: return false
        val validation = revalidateStructure(sync = true)
        if (!validation.isFormed) {
            val partComp = validation.firstMissingName ?: Component.empty()
            player.displayClientMessage(
                Component.translatable(
                    "miehex_revolution.astrolabe.incomplete",
                    validation.matchedStructuralCount,
                    validation.totalStructuralCount,
                    partComp,
                ).withStyle(ChatFormatting.RED),
                true,
            )
            return false
        }
        if (phase != KeystonePhase.READY) {
            player.displayClientMessage(
                Component.translatable("hexcasting.mishap.miehex_revolution.realm.keystone_not_ready", phase.name.lowercase())
                    .withStyle(ChatFormatting.YELLOW),
                true,
            )
            return false
        }

        return try {
            val primary = primaryAccentRgb()
            val secondary = secondaryAccentRgb()
            val palette = RealmPalette.fromColorsAndSeed(primary, secondary, ItemStack.EMPTY)
            performGenesis(server, player.uuid, palette)
            true
        } catch (m: MishapRealmOperation) {
            Miehex_revolution.LOGGER.warn("Astrolabe genesis failed at {}: {}", worldPosition, m.detail)
            player.displayClientMessage(
                Component.translatable("hexcasting.mishap.miehex_revolution.realm.operation_failed", m.detail)
                    .withStyle(ChatFormatting.RED),
                true,
            )
            false
        }
    }

    fun performGenesis(
        server: MinecraftServer,
        casterUuid: UUID,
        palette: RealmPalette,
    ): RealmIota {
        val lvl = level ?: throw MishapRealmOperation(MishapRealmOperation.Reason.OPERATION_FAILED, "No level")
        val validation = revalidateStructure(sync = true)
        if (!validation.isFormed) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.OPERATION_FAILED,
                "Astrolabe sanctuary incomplete (${validation.matchedStructuralCount}/${validation.totalStructuralCount})",
            )
        }
        if (phase == KeystonePhase.OPEN && targetRadius <= builtRadius) {
            return buildRealmIota(server)
                ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
        }
        if (phase != KeystonePhase.READY) {
            throw MishapRealmOperation(
                MishapRealmOperation.Reason.KEYSTONE_NOT_READY,
                phase.name.lowercase(),
            )
        }

        if (!isCreated) {
            val actualOwner = ownerUuid ?: casterUuid
            val outcome = RealmPortalSupport.createRealm(
                server = server,
                sourceLevel = lvl,
                sourcePos = worldPosition,
                actualOwner = actualOwner,
                idTag = "as",
                targetRadius = targetRadius,
                blueprint = blueprint,
                palette = palette,
            )
            ownerUuid = outcome.ownerUuid
            linkedDimId = outcome.dimId
            builtRadius = outcome.builtRadius
            suppliedMaterials.clear()
            suppliedMedia = 0L
            incubationTicks = 0
            phase = KeystonePhase.OPEN
            returnGatePlaced = outcome.returnGatePlaced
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
            suppliedMaterials.clear()
            suppliedMedia = 0L
            incubationTicks = 0
            phase = KeystonePhase.OPEN
            markDirtyAndSync()
        }

        return buildRealmIota(server)
            ?: throw MishapRealmOperation(MishapRealmOperation.Reason.NOT_FOUND)
    }

    fun buildRealmIota(server: MinecraftServer): RealmIota? =
        RealmPortalSupport.buildRealmIota(server, linkedDimId, blueprint, ownerUuid, builtRadius)

    fun teleportPlayerThroughGate(player: ServerPlayer, fromWalkIn: Boolean = false): Boolean {
        val dimId = linkedDimId ?: return false
        return RealmPortalSupport.teleportIntoRealm(
            player = player,
            sourceLevel = level,
            sourcePos = worldPosition,
            dimId = dimId,
            blueprint = blueprint,
            ownerUuid = ownerUuid,
            builtRadius = builtRadius,
            returnGatePlaced = returnGatePlaced,
            fromWalkIn = fromWalkIn,
        ) {
            returnGatePlaced = true
            markDirtyAndSync()
        }
    }

    // === Tick ===

    fun serverTick(level: Level, pos: BlockPos, state: BlockState) {
        serverTickCounter++
        if (serverTickCounter % 20 == 0) {
            revalidateStructure(sync = true)
        }

        if (!items[SLOT_FEEDER].isEmpty && phase == KeystonePhase.CONFIGURING) {
            consumeFeederSlot()
        }

        val req = currentRequirement()
        if (phase == KeystonePhase.CONFIGURING && isStructureFormed && !req.isEmpty && allRequirementsSatisfied(req)) {
            maybeStartIncubation(req)
            markDirtyAndSync()
        } else if (phase == KeystonePhase.INCUBATING) {
            if (req.isEmpty || !allRequirementsSatisfied(req)) {
                phase = if (isCreated && targetRadius <= builtRadius) KeystonePhase.OPEN else KeystonePhase.CONFIGURING
                incubationTicks = 0
                markDirtyAndSync()
            } else if (isStructureFormed) {
                incubationTicks++
                if (incubationTicks >= req.incubationTicks) {
                    phase = KeystonePhase.READY
                    level.playSound(null, pos, SoundEvents.AMETHYST_CLUSTER_BREAK, SoundSource.BLOCKS, 1.0f, 1.25f)
                    level.playSound(null, pos, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.8f, 1.1f)
                    runCatching {
                        IdeaWork.vfxService().play(
                            VfxCue.builder(
                                BuiltinVfxPresets.GENESIS_BLOOM,
                                level.dimension().location(),
                                Vec3.atCenterOf(pos).add(0.0, 1.6, 0.0),
                            )
                                .radius(5.5f)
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
        }

        if (hasOpenGate && isStructureFormed && serverTickCounter % 4 == 0) {
            val server = level.server ?: return
            val gateBox = AABB(
                pos.x - 0.55, pos.y + 0.85, pos.z - 0.55,
                pos.x + 1.55, pos.y + 3.6, pos.z + 1.55,
            )
            RealmPortalSupport.pruneStaleCooldowns(server.tickCount.toLong())
            val players = level.getEntitiesOfClass(ServerPlayer::class.java, gateBox)
            for (player in players) {
                teleportPlayerThroughGate(player, fromWalkIn = true)
            }
        }

        val desiredLight = if (isStructureFormed) phase.lightLevel else 4
        if (state.hasProperty(RealmAstrolabeBlock.LIGHT) && state.getValue(RealmAstrolabeBlock.LIGHT) != desiredLight) {
            level.setBlock(pos, state.setValue(RealmAstrolabeBlock.LIGHT, desiredLight), Block.UPDATE_ALL)
        }
    }

    // === WorldlyContainer (14 slots; hopper inserts into slot 13 feeder) ===

    override fun getSlotsForFace(side: Direction): IntArray = intArrayOf(SLOT_FEEDER)

    override fun canPlaceItemThroughFace(index: Int, stack: ItemStack, dir: Direction?): Boolean =
        index == SLOT_FEEDER && canAcceptFeedItem(stack)

    override fun canTakeItemThroughFace(index: Int, stack: ItemStack, dir: Direction): Boolean = false

    override fun canPlaceItem(index: Int, stack: ItemStack): Boolean = when (index) {
        in SLOT_NOISE_START..SLOT_NOISE_END -> !isCreated && RealmItemHelpers.extractNoiseMap(stack) != null
        SLOT_SKY_COLOR -> !isCreated && RealmItemHelpers.extractSkyColorRgb(stack) != null
        in SLOT_BIOME_START..SLOT_BIOME_END -> !isCreated && stack.item is BiomeSpiritItem
        SLOT_FEEDER -> canAcceptFeedItem(stack)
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
        if (slot == SLOT_FEEDER) {
            consumeFeederSlot()
            setChanged()
            return
        }
        if (!isCreated) {
            rebuildBlueprintFromSlots()
        } else {
            markDirtyAndSync()
        }
    }

    override fun stillValid(player: Player): Boolean {
        val lvl = level ?: return false
        if (lvl.getBlockEntity(worldPosition) !== this) return false
        return player.distanceToSqr(Vec3.atCenterOf(worldPosition)) <= 64.0
    }

    override fun clearContent() {
        items.clear()
        if (!isCreated) {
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
        tag.putInt(KEY_SEA_SETTING, seaLevelSetting)
        skyPresetSetting?.let { tag.putString(KEY_SKY_SETTING, it.key) }
        tag.putBoolean(KEY_FORMED, isStructureFormed)
        tag.putInt(KEY_MATCHED_COUNT, matchedStructureCount)
        if (returnGatePlaced) {
            tag.putBoolean(KEY_RETURN_GATE_PLACED, true)
        }
    }

    override fun load(tag: CompoundTag) {
        super.load(tag)
        items.clear()
        ContainerHelper.loadAllItems(tag, items)
        if (tag.contains(KEY_BLUEPRINT, Tag.TAG_COMPOUND.toInt())) {
            val parsed = RealmBlueprint.fromTag(tag.getCompound(KEY_BLUEPRINT))
            blueprint = parsed ?: RealmBlueprint()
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
        isStructureFormed = tag.getBoolean(KEY_FORMED)
        matchedStructureCount = tag.getInt(KEY_MATCHED_COUNT).coerceIn(0, RealmSanctumStructure.STRUCTURAL_TOTAL)
        returnGatePlaced = tag.getBoolean(KEY_RETURN_GATE_PLACED)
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

        private const val KEY_BLUEPRINT = "blueprint"
        private const val KEY_TARGET_RADIUS = "targetRadius"
        private const val KEY_BUILT_RADIUS = "builtRadius"
        private const val KEY_DIM = "linkedDim"
        private const val KEY_OWNER = "owner"
        private const val KEY_PHASE = "phase"
        private const val KEY_MATERIALS = "materials"
        private const val KEY_MEDIA = "media"
        private const val KEY_INCUBATION = "incubation"
        private const val KEY_SEA_SETTING = "seaSetting"
        private const val KEY_SKY_SETTING = "skySetting"
        private const val KEY_FORMED = "formed"
        private const val KEY_MATCHED_COUNT = "matchedCount"
        private const val KEY_RETURN_GATE_PLACED = "returnGatePlaced"
    }
}
