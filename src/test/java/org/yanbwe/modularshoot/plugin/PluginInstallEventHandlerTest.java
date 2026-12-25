package org.yanbwe.modularshoot.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ApiErrorCode;

/**
 * {@link PluginInstallEventHandler} 无头可测的纯函数：失败原因选择与
 * {@link ApiErrorCode} 到自包含翻译键的回退映射。堆叠事件的分发、容器写回与
 * 音效需要真实菜单/客户端，由 GameTest 的安装流程场景覆盖。
 */
class PluginInstallEventHandlerTest {

    private static String keyOf(Component component) {
        return assertInstanceOf(TranslatableContents.class, component.getContents()).getKey();
    }

    @Test
    void detailMessageAlwaysWinsOverFallback() {
        Component detail = Component.literal("inventory rejected this install");
        assertSame(detail, PluginInstallEventHandler.failureMessage(ApiErrorCode.SLOTS_FULL, detail));
        assertSame(detail, PluginInstallEventHandler.failureMessage(null, detail));
    }

    @Test
    void nullDetailFallsBackToCodeSpecificTranslationKey() {
        assertEquals("modularshoot.install.error.slots_full",
                keyOf(PluginInstallEventHandler.failureMessage(ApiErrorCode.SLOTS_FULL, null)));
        assertEquals("modularshoot.uninstall.error.locked",
                keyOf(PluginInstallEventHandler.failureMessage(ApiErrorCode.LOCKED, null)));
        assertEquals("modularshoot.install.error.generic",
                keyOf(PluginInstallEventHandler.failureMessage(null, null)));
    }

    @Test
    void fallbackKeysCoverInstallOutcomes() {
        assertEquals("modularshoot.install.error.not_plugin", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NOT_A_PLUGIN));
        assertEquals("modularshoot.install.error.no_gun_data", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NOT_A_GUN));
        assertEquals("modularshoot.install.error.no_gun_data", PluginInstallEventHandler.fallbackKey(ApiErrorCode.MISSING_GUN_DATA));
        assertEquals("modularshoot.install.error.missing_definition", PluginInstallEventHandler.fallbackKey(ApiErrorCode.PLUGIN_NOT_FOUND));
        assertEquals("modularshoot.install.error.no_matching_type", PluginInstallEventHandler.fallbackKey(ApiErrorCode.NO_MATCHING_TYPE));
        assertEquals("modularshoot.install.error.slots_full", PluginInstallEventHandler.fallbackKey(ApiErrorCode.SLOTS_FULL));
        assertEquals("modularshoot.install.error.already_installed", PluginInstallEventHandler.fallbackKey(ApiErrorCode.ALREADY_INSTALLED));
        assertEquals("modularshoot.install.error.blocked", PluginInstallEventHandler.fallbackKey(ApiErrorCode.CANCELLED));
        assertEquals("modularshoot.uninstall.error.locked", PluginInstallEventHandler.fallbackKey(ApiErrorCode.LOCKED));
    }

    @Test
    void unmappedOrNullCodesUseGenericFallback() {
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(null));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.INVALID_VALUE));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.EXCLUSIVE_GROUP_CONFLICT));
        assertEquals("modularshoot.install.error.generic", PluginInstallEventHandler.fallbackKey(ApiErrorCode.INVALID_ARGUMENT));
    }
}
