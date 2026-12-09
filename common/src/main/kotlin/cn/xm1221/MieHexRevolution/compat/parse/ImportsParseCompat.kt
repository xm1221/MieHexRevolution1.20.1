package cn.xm1221.MieHexRevolution.compat.parse

import cn.xm1221.MieHexRevolution.Miehex_revolution
import dev.architectury.platform.Platform

/**
 * HexParse（io.yukkuric.hexparse）联动入口。
 *
 * HexParse 为软依赖：本类本身不引用任何 `io.yukkuric.hexparse` 类，
 * 仅在 `Platform.isModLoaded("hexparse")` 成立时才加载并调用 [HexParseSigilsBridge]，
 * 确保未安装 HexParse 时 JVM 类验证不会触发 `NoClassDefFoundError`。
 */
object ImportsParseCompat {

    const val TYPE_IMPORTS = "miehex_revolution:imports"

    @JvmStatic
    fun init() {
        if (!Platform.isModLoaded("hexparse")) return
        try {
            HexParseSigilsBridge.register()
            Miehex_revolution.LOGGER.info("已注册 Sigils（ImportsIota）的 hexparse 解析器")
        } catch (t: Throwable) {
            Miehex_revolution.LOGGER.warn("hexparse 已加载但 Sigils 解析器注册失败", t)
        }
    }
}
