@file:JvmName("Miehex_revolutionClientAbstractions")

package cn.xm1221.MieHexRevolution

import dev.architectury.injectables.annotations.ExpectPlatform
import net.minecraft.client.resources.model.BakedModel
import net.minecraft.resources.ResourceLocation

@ExpectPlatform
fun getStandaloneBakedModel(id: ResourceLocation): BakedModel? {
    throw AssertionError()
}
