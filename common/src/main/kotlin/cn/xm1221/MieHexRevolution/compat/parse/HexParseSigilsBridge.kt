package cn.xm1221.MieHexRevolution.compat.parse

import at.petrak.hexcasting.api.casting.math.HexDir
import at.petrak.hexcasting.api.casting.math.HexPattern
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes
import cn.xm1221.MieHexRevolution.api.casting.iota.ImportsIota
import io.yukkuric.hexparse.api.HexParseAPI
import io.yukkuric.hexparse.misc.StringProcessors
import io.yukkuric.hexparse.parsers.IPlayerBinder
import io.yukkuric.hexparse.parsers.IotaFactory
import io.yukkuric.hexparse.parsers.ParserMain
import io.yukkuric.hexparse.parsers.nbt2str.INbt2Str
import io.yukkuric.hexparse.parsers.str2nbt.IStr2Nbt
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.ListTag
import net.minecraft.nbt.Tag
import net.minecraft.server.level.ServerPlayer
import java.lang.reflect.Method

/**
 * HexParse（io.yukkuric.hexparse）"Sigils" 语法桥接实现。
 * 仅在 [ImportsParseCompat.init] 确认 `hexparse` 已加载后加载本文件。
 */
internal object HexParseSigilsBridge {

    private const val KEY_ENTRIES = "entries"
    private const val KEY_PATTERN = "pattern"
    private const val KEY_VALUE = "value"
    private const val PREFIX = "Sigils"
    private const val SEP_ENTRY = '、'
    private const val SEP_KV = '→'
    private const val SEP_LIST_OPEN = '｛'
    private const val SEP_LIST_CLOSE = '｝'
    private const val SEP_LIST_ITEM = '，'
    private const val MAX_NESTING = 16

    /**
     * 笔顺签名的方向码 → [HexDir]。
     *
     * 大写码特意避开小写 `[wedsaq]`：HexParse 自带的 TO_RAW_PATTERN 只认
     * `^_[wedsaq]*$`（且固定 EAST 起始），我们的键形如 `_NE_aqaa`，中间有 `_`、
     * 方向码是大写，绝不会被它抢先匹配。
     */
    private val HEX_DIR_BY_CODE = mapOf(
        "NE" to HexDir.NORTH_EAST,
        "E" to HexDir.EAST,
        "SE" to HexDir.SOUTH_EAST,
        "SW" to HexDir.SOUTH_WEST,
        "W" to HexDir.WEST,
        "NW" to HexDir.NORTH_WEST,
    )

    private val HEX_DIR_CODE_OF = HEX_DIR_BY_CODE.entries.associate { (code, dir) -> dir to code }

    /** 我们自己的带起始方向笔顺签名：`_` + 方向码 + `_` + 角度签名。 */
    private val RAW_PATTERN = Regex("^_(NE|E|SE|SW|W|NW)_([wedsaq]*)$")

    /** 递归值（嵌套 Sigils / 列表）的深度守卫。 */
    private val depth = ThreadLocal.withInitial { 0 }

    fun register() {
        HexParseAPI.AddForthParser(SigilsForthParser)
        HexParseAPI.AddBackParser(SigilsBackParser)
    }

    /** 字符串 → NBT：`Sigils:图案→值、图案→值` 变成序列化后的 ImportsIota tag。 */
    object SigilsForthParser : IStr2Nbt {
        override fun match(node: String): Boolean =
            node == PREFIX || node.startsWith("$PREFIX:") || node.startsWith("$PREFIX：")

        override fun parse(node: String): CompoundTag {
            var body = node.removePrefix(PREFIX)
            // 剥掉边界冒号（半角或全角）
            if (body.startsWith(":") || body.startsWith("：")) body = body.substring(1)

            val entries = ListTag()
            if (body.isNotEmpty()) {
                val parts = body.split(SEP_ENTRY)
                if (parts.size > ImportsIota.MAX_IMPORTS) {
                    throw IllegalArgumentException(
                        "Sigils 条目过多：${parts.size} > ${ImportsIota.MAX_IMPORTS}"
                    )
                }
                val nest = depth.get()
                if (nest >= MAX_NESTING) throw IllegalArgumentException("Sigils 嵌套过深")
                depth.set(nest + 1)
                try {
                    for (part in parts) {
                        val arrow = part.indexOf(SEP_KV)
                        if (arrow <= 0) {
                            throw IllegalArgumentException(
                                "Sigils 条目格式错误，应为 图案→值：$part"
                            )
                        }
                        val patStr = part.substring(0, arrow)
                        val valStr = part.substring(arrow + 1)
                        if (patStr.isEmpty() || valStr.isEmpty()) {
                            throw IllegalArgumentException("Sigils 条目中图案/值为空：$part")
                        }
                        val patTag = parsePatternToken(patStr)
                        if (patTag.getString(HexIotaTypes.KEY_TYPE) != IotaFactory.TYPE_PATTERN) {
                            throw IllegalArgumentException("不是图案：$patStr")
                        }
                        val valTag = parseValueToken(valStr)
                        val entry = CompoundTag()
                        entry.put(KEY_PATTERN, patTag)
                        entry.put(KEY_VALUE, valTag)
                        entries.add(entry)
                    }
                } finally {
                    if (nest == 0) depth.remove() else depth.set(nest)
                }
            }

            val data = CompoundTag()
            data.put(KEY_ENTRIES, entries)
            return IotaFactory.makeType(ImportsParseCompat.TYPE_IMPORTS, data)
        }

        private fun parsePatternToken(s: String): CompoundTag {
            RAW_PATTERN.matchEntire(s)?.let { m ->
                val dir = HEX_DIR_BY_CODE.getValue(m.groupValues[1])
                return IotaFactory.makePattern(m.groupValues[2], dir)
            }
            return ParserMain.ParseSingleNode(s)
                ?: throw IllegalArgumentException("未知图案：$s")
        }

        private fun parseValueToken(s: String): CompoundTag {
            if (s.startsWith(SEP_LIST_OPEN.toString())) {
                if (!s.endsWith(SEP_LIST_CLOSE.toString())) {
                    throw IllegalArgumentException("列表值缺少右花括号：$s")
                }
                val nest = depth.get()
                if (nest >= MAX_NESTING) throw IllegalArgumentException("Sigils 列表嵌套过深")
                depth.set(nest + 1)
                try {
                    val inner = s.substring(1, s.length - 1)
                    val subs = ListTag()
                    if (inner.isNotEmpty()) {
                        for (elem in splitListTopLevel(inner)) {
                            subs.add(parseValueToken(elem))
                        }
                    }
                    return IotaFactory.makeList(subs)
                } finally {
                    if (nest == 0) depth.remove() else depth.set(nest)
                }
            }
            return ParserMain.ParseSingleNode(s)
                ?: throw IllegalArgumentException("未知值：$s")
        }

        private fun splitListTopLevel(s: String): List<String> {
            val res = mutableListOf<String>()
            var d = 0
            val cur = StringBuilder()
            for (ch in s) {
                when {
                    ch == SEP_LIST_OPEN -> {
                        d++
                        cur.append(ch)
                    }
                    ch == SEP_LIST_CLOSE -> {
                        d--
                        if (d < 0) throw IllegalArgumentException("列表值括号不配对：$s")
                        cur.append(ch)
                    }
                    ch == SEP_LIST_ITEM && d == 0 -> {
                        res.add(cur.toString())
                        cur.setLength(0)
                    }
                    else -> cur.append(ch)
                }
            }
            if (d != 0) throw IllegalArgumentException("列表值括号不配对：$s")
            res.add(cur.toString())
            return res
        }
    }

    /** NBT → 字符串：序列化后的 ImportsIota tag 变成 `Sigils:图案→值、图案→值`。 */
    object SigilsBackParser : INbt2Str, IPlayerBinder {
        private val boundPlayer = ThreadLocal<ServerPlayer?>()

        override fun BindPlayer(p: ServerPlayer) {
            boundPlayer.set(p)
        }

        override fun match(node: CompoundTag): Boolean = isType(node, ImportsParseCompat.TYPE_IMPORTS)

        override fun parse(node: CompoundTag): String {
            val p = boundPlayer.get()
            try {
                val data = node.getCompound(HexIotaTypes.KEY_DATA)
                val entries = data.getList(KEY_ENTRIES, Tag.TAG_COMPOUND.toInt())
                val sb = StringBuilder(PREFIX + ":")
                for (i in 0 until entries.size) {
                    if (i > 0) sb.append(SEP_ENTRY)
                    val entry = entries.getCompound(i)
                    val patStr = strokeKey(entry.getCompound(KEY_PATTERN))
                    val valStr = parseIotaNoMeta(entry.getCompound(KEY_VALUE), p)
                    sb.append(patStr).append(SEP_KV).append(valStr)
                }
                return sb.toString()
            } finally {
                boundPlayer.remove()
            }
        }

        private fun strokeKey(patTag: CompoundTag): String {
            val pattern = HexPattern.fromNBT(patTag.getCompound(HexIotaTypes.KEY_DATA))
            val dirCode = HEX_DIR_CODE_OF[pattern.startDir] ?: "E"
            return "_" + dirCode + "_" + pattern.anglesSignature()
        }

        private fun parseIotaNoMeta(tag: CompoundTag, p: ServerPlayer?): String {
            if (tag.getString(HexIotaTypes.KEY_TYPE) == IotaFactory.TYPE_LIST) {
                val subs = tag.getList(HexIotaTypes.KEY_DATA, Tag.TAG_COMPOUND.toInt())
                val sb = StringBuilder()
                sb.append(SEP_LIST_OPEN)
                for (i in 0 until subs.size) {
                    if (i > 0) sb.append(SEP_LIST_ITEM)
                    sb.append(parseIotaNoMeta(subs.getCompound(i), p))
                }
                sb.append(SEP_LIST_CLOSE)
                return sb.toString()
            }
            val raw = NBT2STR_INTERNAL?.let { m ->
                runCatching { m.invoke(null, tag, p, 0, false) as? String }.getOrNull()
            }
            if (raw != null) return StringProcessors.READ_DEFAULT.apply(raw)
            return ParserMain.ParseIotaNbt(tag, p, StringProcessors.READ_DEFAULT)
        }

        private val NBT2STR_INTERNAL: Method? = runCatching {
            ParserMain::class.java.getDeclaredMethod(
                "_parseIotaNbt",
                CompoundTag::class.java,
                ServerPlayer::class.java,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType
            ).apply { isAccessible = true }
        }.getOrNull()
    }
}
