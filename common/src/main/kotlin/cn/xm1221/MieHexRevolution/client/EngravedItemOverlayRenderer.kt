package cn.xm1221.MieHexRevolution.client

import cn.xm1221.MieHexRevolution.api.item.EngravedItem
import cn.xm1221.MieHexRevolution.api.item.EngravedItems
import cn.xm1221.MieHexRevolution.getStandaloneBakedModel
import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.block.model.BakedQuad
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManagerReloadListener
import net.minecraft.util.RandomSource
import net.minecraft.world.inventory.InventoryMenu
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import java.util.Collections
import java.util.IdentityHashMap
import java.util.LinkedHashSet

/**
 * 刻印物品叠层模型注册与渲染器：
 * 在基础物品绘制完成后，取对应的独立叠层 [BakedModel]，套用基础模型的 [net.minecraft.client.renderer.block.model.ItemTransforms]
 * 并沿模型中心做微量 Z 轴外扩，再以 cutout 通道叠画于本体之上。
 */
object EngravedItemOverlayRenderer {

    private const val QUAD_SEED = 42L

    private val registeredModels: MutableSet<ResourceLocation> = Collections.synchronizedSet(
        LinkedHashSet<ResourceLocation>().apply {
            add(EngravedItems.OVERLAY_STAFF)
            add(EngravedItems.OVERLAY_CYPHER)
            add(EngravedItems.OVERLAY_TRINKET)
            add(EngravedItems.OVERLAY_ARTIFACT)
            add(EngravedItems.OVERLAY_GENERIC)
        },
    )

    private val quadCache = IdentityHashMap<BakedModel, List<BakedQuad>>()

    private val overlayRenderType: RenderType by lazy {
        RenderType.entityCutout(InventoryMenu.BLOCK_ATLAS)
    }

    val RELOAD_LISTENER: ResourceManagerReloadListener = ResourceManagerReloadListener {
        clearModelCache()
    }

    @JvmStatic
    fun registerOverlayModel(id: ResourceLocation) {
        registeredModels.add(id)
    }

    @JvmStatic
    fun allRegisteredModels(): Set<ResourceLocation> = synchronized(registeredModels) {
        LinkedHashSet(registeredModels)
    }

    fun clearModelCache() {
        quadCache.clear()
    }

    fun renderOverlay(
        stack: ItemStack,
        displayContext: ItemDisplayContext,
        leftHand: Boolean,
        poseStack: PoseStack,
        buffer: MultiBufferSource,
        combinedLight: Int,
        combinedOverlay: Int,
        baseModel: BakedModel,
    ) {
        if (stack.isEmpty || !EngravedItems.isEngraved(stack)) return
        val overlayId = when {
            stack.item is EngravedItem -> (stack.item as EngravedItem).getEngravedOverlayModel(stack)
            EngravedItems.isAlmightyStaff(stack) && !baseModel.isGui3d -> EngravedItems.OVERLAY_STAFF
            else -> null
        } ?: return
        val overlayModel = getStandaloneBakedModel(overlayId) ?: return
        if (overlayModel === Minecraft.getInstance().modelManager.missingModel) return

        val quads = collectQuads(overlayModel)
        if (quads.isEmpty()) return

        poseStack.pushPose()
        baseModel.transforms.getTransform(displayContext).apply(leftHand, poseStack)
        poseStack.scale(1.004f, 1.004f, 1.12f)
        poseStack.translate(-0.5, -0.5, -0.5)
        val pose = poseStack.last()
        val consumer = buffer.getBuffer(overlayRenderType)
        for (quad in quads) {
            consumer.putBulkData(pose, quad, 1f, 1f, 1f, 1f, combinedLight, combinedOverlay)
        }
        poseStack.popPose()
    }

    private fun collectQuads(model: BakedModel): List<BakedQuad> {
        quadCache[model]?.let { return it }

        val random = RandomSource.create(QUAD_SEED)
        val quads = ArrayList<BakedQuad>()
        for (direction in Direction.entries) {
            random.setSeed(QUAD_SEED)
            quads.addAll(model.getQuads(null, direction, random))
        }
        random.setSeed(QUAD_SEED)
        quads.addAll(model.getQuads(null, null, random))

        quadCache[model] = quads
        return quads
    }
}
