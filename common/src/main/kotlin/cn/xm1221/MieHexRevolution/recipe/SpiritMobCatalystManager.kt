package cn.xm1221.MieHexRevolution.recipe

import cn.xm1221.MieHexRevolution.Miehex_revolution
import cn.xm1221.MieHexRevolution.item.BiomeSpiritMobEntry
import cn.xm1221.ideawork.api.biome.MobSpawnEntry
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.core.registries.Registries
import net.minecraft.resources.ResourceLocation
import net.minecraft.server.packs.resources.ResourceManager
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener
import net.minecraft.tags.TagKey
import net.minecraft.util.profiling.ProfilerFiller
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/**
 * Data-driven item/tag -> mob spawn catalyst mapping loaded from
 * `data/<namespace>/spirit_mob_catalysts/<name>.json`.
 */
object SpiritMobCatalystManager : SimpleJsonResourceReloadListener(
    GsonBuilder().create(),
    "spirit_mob_catalysts",
) {

    private val BLOCKED_ENTITIES: Set<ResourceLocation> = setOf(
        ResourceLocation("minecraft", "ender_dragon"),
        ResourceLocation("minecraft", "wither"),
        ResourceLocation("minecraft", "warden"),
        ResourceLocation("minecraft", "elder_guardian"),
        ResourceLocation("minecraft", "player"),
        ResourceLocation("minecraft", "lightning_bolt"),
        ResourceLocation("minecraft", "tnt"),
        ResourceLocation("minecraft", "falling_block"),
    )

    private data class CatalystRule(
        val itemId: ResourceLocation?,
        val tagKey: TagKey<Item>?,
        val entry: BiomeSpiritMobEntry,
    )

    @Volatile
    private var loadedItemRules: Map<ResourceLocation, BiomeSpiritMobEntry> = emptyMap()

    @Volatile
    private var loadedTagRules: List<CatalystRule> = emptyList()

    override fun apply(
        objects: MutableMap<ResourceLocation, JsonElement>,
        resourceManager: ResourceManager,
        profiler: ProfilerFiller,
    ) {
        val nextItems = LinkedHashMap<ResourceLocation, BiomeSpiritMobEntry>()
        val nextTags = ArrayList<CatalystRule>()

        for ((fileId, json) in objects) {
            if (!json.isJsonObject) continue
            val entries = json.asJsonObject.getAsJsonArray("entries") ?: continue
            for (elem in entries) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val entityId = ResourceLocation.tryParse(obj.get("entity")?.asString ?: "") ?: continue
                if (entityId in BLOCKED_ENTITIES) continue
                if (!BuiltInRegistries.ENTITY_TYPE.containsKey(entityId)) continue

                val category = obj.get("category")?.asString ?: "creature"
                if (category !in MobSpawnEntry.VALID_CATEGORIES) continue
                val weight = (obj.get("weight")?.asInt ?: 10).coerceIn(1, 200)
                val minCount = (obj.get("minCount")?.asInt ?: 1).coerceIn(1, 16)
                val maxCount = (obj.get("maxCount")?.asInt ?: minCount).coerceIn(minCount, 16)
                val mobEntry = BiomeSpiritMobEntry(entityId, category, weight, minCount, maxCount)

                val itemRaw = obj.get("item")?.asString
                val tagRaw = obj.get("tag")?.asString
                if (!itemRaw.isNullOrBlank()) {
                    val itemId = ResourceLocation.tryParse(itemRaw) ?: continue
                    nextItems[itemId] = mobEntry
                } else if (!tagRaw.isNullOrBlank()) {
                    val tagId = ResourceLocation.tryParse(tagRaw) ?: continue
                    nextTags.add(CatalystRule(null, TagKey.create(Registries.ITEM, tagId), mobEntry))
                } else {
                    Miehex_revolution.LOGGER.debug("Skipping spirit_mob_catalyst entry in {} without item or tag", fileId)
                }
            }
        }

        loadedItemRules = nextItems
        loadedTagRules = nextTags
        Miehex_revolution.LOGGER.info(
            "Loaded {} item and {} tag spirit mob catalyst rules",
            nextItems.size,
            nextTags.size,
        )
    }

    fun resolve(stack: ItemStack): BiomeSpiritMobEntry? {
        if (stack.isEmpty) return null
        val itemId = BuiltInRegistries.ITEM.getKey(stack.item)

        loadedItemRules[itemId]?.let { return it }
        for (rule in loadedTagRules) {
            val tagKey = rule.tagKey ?: continue
            if (stack.`is`(tagKey)) {
                return rule.entry
            }
        }

        if (loadedItemRules.isEmpty() && loadedTagRules.isEmpty()) {
            return BUILTIN_FALLBACK[stack.item]
        }
        return null
    }

    private val BUILTIN_FALLBACK: Map<Item, BiomeSpiritMobEntry> by lazy {
        mapOf(
            Items.BEEF to BiomeSpiritMobEntry(ResourceLocation("minecraft", "cow"), "creature", 10, 2, 4),
            Items.PORKCHOP to BiomeSpiritMobEntry(ResourceLocation("minecraft", "pig"), "creature", 10, 2, 4),
            Items.MUTTON to BiomeSpiritMobEntry(ResourceLocation("minecraft", "sheep"), "creature", 12, 2, 4),
            Items.CHICKEN to BiomeSpiritMobEntry(ResourceLocation("minecraft", "chicken"), "creature", 10, 2, 4),
            Items.RABBIT_FOOT to BiomeSpiritMobEntry(ResourceLocation("minecraft", "rabbit"), "creature", 8, 2, 3),
            Items.HONEYCOMB to BiomeSpiritMobEntry(ResourceLocation("minecraft", "bee"), "creature", 8, 1, 3),
            Items.BONE to BiomeSpiritMobEntry(ResourceLocation("minecraft", "wolf"), "creature", 8, 2, 4),
            Items.SWEET_BERRIES to BiomeSpiritMobEntry(ResourceLocation("minecraft", "fox"), "creature", 8, 2, 4),
            Items.RED_MUSHROOM to BiomeSpiritMobEntry(ResourceLocation("minecraft", "mooshroom"), "creature", 8, 2, 4),
            Items.AXOLOTL_BUCKET to BiomeSpiritMobEntry(ResourceLocation("minecraft", "axolotl"), "axolotls", 10, 2, 4),
            Items.GLOW_INK_SAC to BiomeSpiritMobEntry(ResourceLocation("minecraft", "glow_squid"), "underground_water_creature", 10, 2, 4),
            Items.INK_SAC to BiomeSpiritMobEntry(ResourceLocation("minecraft", "squid"), "water_creature", 10, 2, 4),
            Items.COD to BiomeSpiritMobEntry(ResourceLocation("minecraft", "cod"), "water_ambient", 10, 3, 6),
            Items.SALMON to BiomeSpiritMobEntry(ResourceLocation("minecraft", "salmon"), "water_ambient", 10, 2, 4),
            Items.TROPICAL_FISH to BiomeSpiritMobEntry(ResourceLocation("minecraft", "tropical_fish"), "water_ambient", 12, 3, 6),
            Items.ENDER_PEARL to BiomeSpiritMobEntry(ResourceLocation("minecraft", "enderman"), "monster", 10, 1, 4),
            Items.SLIME_BALL to BiomeSpiritMobEntry(ResourceLocation("minecraft", "slime"), "monster", 15, 1, 3),
            Items.SPIDER_EYE to BiomeSpiritMobEntry(ResourceLocation("minecraft", "spider"), "monster", 20, 2, 4),
            Items.ROTTEN_FLESH to BiomeSpiritMobEntry(ResourceLocation("minecraft", "zombie"), "monster", 20, 2, 4),
            Items.GUNPOWDER to BiomeSpiritMobEntry(ResourceLocation("minecraft", "creeper"), "monster", 15, 1, 2),
        )
    }
}
