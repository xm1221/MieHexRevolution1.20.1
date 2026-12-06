@file:JvmName("Miehex_revolutionClientAbstractionsImpl")

package cn.xm1221.MieHexRevolution.fabric

import net.fabricmc.fabric.api.client.model.loading.v1.FabricBakedModelManager
import net.minecraft.client.Minecraft
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.resources.ResourceLocation

fun getStandaloneBakedModel(id: ResourceLocation): BakedModel? =
    (Minecraft.getInstance().modelManager as FabricBakedModelManager).getModel(id)
