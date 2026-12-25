package org.yanbwe.modularshoot.config;

import com.electronwill.nightconfig.core.UnmodifiableConfig;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.support.LangFiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reads the translation keys from the real built COMMON config spec instead of
 * trusting that a key with a similar spelling exists in a language file.
 *
 * <p>NeoForge's configuration screen asks each {@code ValueSpec} for its
 * translation key and uses {@code key + ".tooltip"} for the tooltip. For a
 * group node (which has no {@code ValueSpec}) it asks the spec for the level
 * translation registered when the group is pushed, then uses the same
 * {@code ".tooltip"} suffix and {@code ".button"} for the entry button.
 * Registering a group key is therefore required to avoid the raw-key
 * fallback; registering a value key is required for nested values because the
 * fallback only knows the leaf name.</p>
 */
class ModularShootCommonConfigTranslationTest {

    private static final String PREFIX = "modularshoot.configuration.";

    private record ExpectedValue(String path, String translationKey, Object defaultValue, Number min, Number max) {
        boolean hasRange() {
            return min != null;
        }
    }

    /** Full defaults and inclusive ranges of the ten shipped COMMON values. */
    private static final List<ExpectedValue> EXPECTED_VALUES = List.of(
            new ExpectedValue("bulletSync.closeDistance", PREFIX + "bulletSync.closeDistance", 32.0, 8.0, 128.0),
            new ExpectedValue("bulletSync.midDistance", PREFIX + "bulletSync.midDistance", 64.0, 16.0, 256.0),
            new ExpectedValue("bulletSync.midIntervalTicks", PREFIX + "bulletSync.midIntervalTicks", 2, 1, 20),
            new ExpectedValue("bulletSync.farIntervalTicks", PREFIX + "bulletSync.farIntervalTicks", 4, 1, 40),
            new ExpectedValue("bulletSync.fullSyncIntervalTicks", PREFIX + "bulletSync.fullSyncIntervalTicks", 100L, 20L, 1200L),
            new ExpectedValue("bulletLimits.perDimension", PREFIX + "bulletLimits.perDimension", 4096, 1, 65536),
            new ExpectedValue("bulletLimits.perPlayer", PREFIX + "bulletLimits.perPlayer", 512, 1, 65536),
            new ExpectedValue("bulletLimits.maxLifetimeTicks", PREFIX + "bulletLimits.maxLifetimeTicks", 1200, 20, 72000),
            new ExpectedValue("actionThrottle.minIntervalTicks", PREFIX + "actionThrottle.minIntervalTicks", 2, 1, 20),
            new ExpectedValue("strict_data", PREFIX + "strict_data", false, null, null));

    private static final List<String> GROUPS = List.of("bulletSync", "bulletLimits", "actionThrottle");

    private static void collectValues(UnmodifiableConfig tree, String prefix,
                                      Map<String, ModConfigSpec.ConfigValue<?>> out) {
        for (Map.Entry<String, Object> entry : tree.valueMap().entrySet()) {
            String path = prefix.isEmpty() ? entry.getKey() : prefix + "." + entry.getKey();
            Object node = entry.getValue();
            if (node instanceof ModConfigSpec.ConfigValue<?> value) {
                assertEquals(path, String.join(".", value.getPath()), "ConfigValue path mismatch");
                assertNull(out.put(path, value), "duplicate config path: " + path);
            } else if (node instanceof UnmodifiableConfig nested) {
                collectValues(nested, path, out);
            } else {
                throw new AssertionError("unexpected config node at " + path + ": " + node);
            }
        }
    }

    private static Map<String, ModConfigSpec.ConfigValue<?>> actualValues() {
        Map<String, ModConfigSpec.ConfigValue<?>> values = new LinkedHashMap<>();
        collectValues(ModularShootCommonConfig.SPEC.getValues(), "", values);
        return values;
    }

    private static void assertNonBlank(Map<String, String> language, String key, String file) {
        String value = language.get(key);
        assertNotNull(value, file + " is missing the actual config translation key " + key);
        assertFalse(value.isBlank(), file + " has blank text for " + key);
    }

    @Test
    void everyCommonValueSpecExposesItsFullKeyAndKeepsDefaultsAndRanges() {
        Map<String, ModConfigSpec.ConfigValue<?>> actual = actualValues();
        Set<String> expectedPaths = new LinkedHashSet<>();
        EXPECTED_VALUES.forEach(expected -> expectedPaths.add(expected.path()));
        assertEquals(expectedPaths, actual.keySet(), "the shipped COMMON spec must contain exactly these ten values");

        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (ExpectedValue expected : EXPECTED_VALUES) {
            ModConfigSpec.ConfigValue<?> value = actual.get(expected.path());
            assertNotNull(value, "missing value " + expected.path());
            ModConfigSpec.ValueSpec spec = value.getSpec();
            assertNotNull(spec, "missing built ValueSpec for " + expected.path());
            assertEquals(expected.translationKey(), spec.getTranslationKey(),
                    expected.path() + " must register its complete grouped translation key explicitly");
            assertEquals(expected.defaultValue(), value.getDefault(), expected.path() + " default changed");
            assertEquals(expected.defaultValue(), spec.getDefault(), expected.path() + " ValueSpec default changed");
            if (expected.hasRange()) {
                ModConfigSpec.Range<?> range = spec.getRange();
                assertNotNull(range, expected.path() + " must remain range-limited");
                assertEquals(expected.min(), range.getMin(), expected.path() + " minimum changed");
                assertEquals(expected.max(), range.getMax(), expected.path() + " maximum changed");
            } else {
                assertNull(spec.getRange(), expected.path() + " is a plain boolean without a numeric range");
            }
            for (Map.Entry<String, Map<String, String>> language : Map.of("zh_cn.json", zh, "en_us.json", en).entrySet()) {
                assertNonBlank(language.getValue(), expected.translationKey(), language.getKey());
                assertNonBlank(language.getValue(), expected.translationKey() + ".tooltip", language.getKey());
            }
        }
    }

    @Test
    void groupNodesResolveTheirRegisteredTitleTooltipAndButtonInBothLanguages() {
        Map<String, String> zh = LangFiles.zh();
        Map<String, String> en = LangFiles.en();
        for (String group : GROUPS) {
            List<String> path = List.of(group);
            Object node = ModularShootCommonConfig.SPEC.getSpec().get(path);
            assertNotNull(node, "missing group " + group);
            assertFalse(node instanceof ModConfigSpec.ValueSpec,
                    group + " must be a section node so the screen resolves it through the level translation map");
            String titleKey = PREFIX + group;
            assertEquals(titleKey, ModularShootCommonConfig.SPEC.getLevelTranslationKey(path),
                    group + " must register a level translation key instead of falling back to the raw group key");
            for (Map.Entry<String, Map<String, String>> language : Map.of("zh_cn.json", zh, "en_us.json", en).entrySet()) {
                assertNonBlank(language.getValue(), titleKey, language.getKey());
                assertNonBlank(language.getValue(), titleKey + ".tooltip", language.getKey());
                assertNonBlank(language.getValue(), titleKey + ".button", language.getKey());
            }
        }
    }
}
