package cn.xm1221.MieHexRevolution.casting.actions.useful

import at.petrak.hexcasting.api.casting.castables.ConstMediaAction
import at.petrak.hexcasting.api.casting.eval.CastingEnvironment
import at.petrak.hexcasting.api.casting.getInt
import at.petrak.hexcasting.api.casting.iota.Iota
import at.petrak.hexcasting.api.casting.mishaps.MishapBadCaster
import at.petrak.hexcasting.api.casting.mishaps.MishapBadOffhandItem
import at.petrak.hexcasting.common.items.storage.ItemSpellbook

class OpPages : ConstMediaAction {
    override val argc: Int
        get() = 1

    override fun execute(
        args: List<Iota>,
        env: CastingEnvironment,
    ): List<Iota> {
        val caster = env.castingEntity ?: throw MishapBadCaster()
        val idx = args.getInt(0, argc)
        val book = caster.getItemInHand(env.otherHand)
        if (book.item is ItemSpellbook) {
            if (idx > 0) {
                repeat(idx.coerceAtMost(ItemSpellbook.MAX_PAGES)) {
                    ItemSpellbook.rotatePageIdx(book, true, env.world)
                }
            }
            return listOf()
        }
        throw MishapBadOffhandItem.of(book, "spellbook")
    }
}
