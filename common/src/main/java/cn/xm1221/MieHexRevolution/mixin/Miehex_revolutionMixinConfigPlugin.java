package cn.xm1221.MieHexRevolution.mixin;

import cn.xm1221.MieHexRevolution.Miehex_revolution;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

// disable MixinDatagenMain if we're not running the datagen task, since it's not necessary at any other time
public class Miehex_revolutionMixinConfigPlugin implements IMixinConfigPlugin {
    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("cn.xm1221.MieHexRevolution.mixin.MixinDatagenMain")) {
            var shouldApply = System.getProperty("miehex_revolution.apply-datagen-mixin", "false").equals("true");
            if (shouldApply) {
                LogManager.getLogger(Miehex_revolution.MODID).warn("Applying datagen mixin to {}. This should not happen if not running datagen!", targetClassName);
            }
            return shouldApply;
        }
        return true;
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        // 开发环境（Fabric/Forge）直接运行在 Mojmap（named）下；Forge 开发环境的 refmap remapper
        // 只会从 SRG 映射到 Mojmap，无法处理 common 产出的 intermediary（class_638 等）refmap。
        // 仅在非开发环境（正式打包 jar）启用 refmap，避免全局 disableRefMap 误伤 inline 等依赖。
        if (Boolean.getBoolean("fabric.development")) {
            return null;
        }
        return "miehex_revolution-common.refmap.json";
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {}

    @Override
    public List<String> getMixins() { return null; }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {}
}
