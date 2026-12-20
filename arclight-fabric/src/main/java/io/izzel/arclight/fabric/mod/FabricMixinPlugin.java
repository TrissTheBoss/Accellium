package io.izzel.arclight.fabric.mod;

import io.izzel.arclight.api.ArclightPlatform;
import io.izzel.arclight.boot.AbstractBootstrap;
import io.izzel.arclight.common.mod.ArclightCommon;
import io.izzel.arclight.common.mod.ArclightMixinPlugin;
import io.izzel.arclight.i18n.ArclightConfig;
import io.izzel.arclight.i18n.ArclightLocale;
import io.izzel.arclight.mixin.MixinTools;
import org.apache.logging.log4j.LogManager;
import org.slf4j.LoggerFactory;

public class FabricMixinPlugin extends ArclightMixinPlugin implements AbstractBootstrap {

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.DensityVolumeMixin")
            && System.getProperty("accellium.opencl.worker") == null) {
            return false;
        }
        if (mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.PerlinGradientMixin")
            && !Boolean.getBoolean("accellium.cpu.perlinGradientTable")) {
            return false;
        }
        if (mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.PaletteScratchMixin")
            && !Boolean.getBoolean("accellium.cpu.paletteScratch")) {
            return false;
        }
        if (mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.PalettedContainerMixin")
            && "false".equalsIgnoreCase(System.getProperty("accellium.cpu.singleValuePalette"))) {
            return false;
        }
        if ((mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.MaterialSystemMixin")
            || mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.world.level.MaterialRuleContextMixin"))
            && !Boolean.getBoolean("accellium.cpu.surfaceDensityScratch")) {
            return false;
        }
        if ((mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.server.level.ChunkTaskQueueProfileMixin")
            || mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.server.level.ChunkReadinessProfileMixin")
            || mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.server.level.PlayerTicketSlotProfileMixin")
            || mixinClassName.equals("io.izzel.arclight.fabric.mixin.core.server.level.PlayerTicketReadinessProfileMixin"))
            && !Boolean.getBoolean("accellium.profile.chunkQueue")) {
            return false;
        }
        return super.shouldApplyMixin(targetClassName, mixinClassName);
    }

    @Override
    public void onLoad(String mixinPackage) {
        ArclightCommon.setInstance(new FabricCommonImpl());
        super.onLoad(mixinPackage);
        MixinTools.setup();
        LoggerFactory.getLogger("Arclight").info(
            ArclightLocale.getInstance().format("i18n.using-language", ArclightConfig.spec().getLocale().getCurrent(), ArclightConfig.spec().getLocale().getFallback())
        );
        try {
            this.setupMod(ArclightPlatform.FABRIC, false);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(LogManager::shutdown, "log flusher"));
    }
}
