package org.yanbwe.modularshoot.shooting;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.variant.VariantPoolService;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 射击热路径单次解析测试（计划 §阶段 1 / 任务 1.2）。
 *
 * <p>{@link ShootingEngine#fire} 需要活的 {@code ServerPlayer}，纯 JUnit 进程无法构造，
 * 因此这里通过计数 {@link RegistryAccess} 观察引擎委托的生产 seam：
 * {@link ShootingEngine#lookupGunDefinition} 解析一次后，预解析重载
 * {@code TraitMergeService.computeTraits(..., GunDefinition)} 不再访问 {@code guns} 注册表；
 * 每个已安装插件在组装变体池时只解析一次；{@code attribute_meta} 解析按注册表实例缓存。
 * 真实 {@code ServerPlayer} 的 {@code fire} 路径由 GameTest 端到端覆盖。</p>
 *
 * <p>无头环境由 {@link TestRegistryAccess} 统一初始化并按真实资源位置注册组件；
 * 绑定失败直接抛出带初始化步骤的异常，不再以假设失败跳过。</p>
 */
class ShootingEngineHotPathTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:hotpath_gun");
    private static final ResourceLocation PLUGIN_A = ResourceLocation.parse("modularshoot:hotpath_plugin_a");
    private static final ResourceLocation PLUGIN_B = ResourceLocation.parse("modularshoot:hotpath_plugin_b");
    private static final ResourceLocation VARIANT_A = ResourceLocation.parse("modularshoot:variant_a");
    private static final ResourceLocation VARIANT_B = ResourceLocation.parse("modularshoot:variant_b");
    private static final ResourceLocation TRAIT_AUTO_FIRE = ResourceLocation.parse("modularshoot:auto_fire");
    private static final ResourceLocation TRAIT_SILENT = ResourceLocation.parse("modularshoot:silent");
    private static final ResourceLocation LOGICAL_ID = ResourceLocation.parse("modularshoot:hotpath_attr");

    // ---- Environment bootstrap (probe-verified bridge, see class javadoc) -

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    // ---- Counting infrastructure ------------------------------------------

    /** A {@link RegistryAccess} that counts per-key {@link #registry} lookups. */
    private static final class CountingRegistryAccess implements RegistryAccess {
        private final RegistryAccess delegate;
        final AtomicInteger gunRegistryCalls = new AtomicInteger();
        final AtomicInteger pluginRegistryCalls = new AtomicInteger();

        CountingRegistryAccess(RegistryAccess delegate) {
            this.delegate = delegate;
        }

        @Override
        public <E> Optional<Registry<E>> registry(ResourceKey<? extends Registry<? extends E>> key) {
            if (ModularShootRegistries.GUNS_KEY.equals(key)) {
                gunRegistryCalls.incrementAndGet();
            } else if (ModularShootRegistries.PLUGINS_KEY.equals(key)) {
                pluginRegistryCalls.incrementAndGet();
            }
            return delegate.registry(key);
        }

        @Override
        public Stream<RegistryAccess.RegistryEntry<?>> registries() {
            return delegate.registries();
        }
    }

    /** A {@link MappedRegistry} counting {@link #get} invocations. */
    private static final class CountingAttributeMetaRegistry extends MappedRegistry<AttributeMeta> {
        final AtomicInteger getCalls = new AtomicInteger();

        CountingAttributeMetaRegistry() {
            super(ModularShootRegistries.ATTRIBUTE_META_KEY, Lifecycle.stable());
        }

        @Override
        public AttributeMeta get(ResourceLocation id) {
            getCalls.incrementAndGet();
            return super.get(id);
        }
    }

    // ---- Definition builders ----------------------------------------------

    private static GunDefinition gunWithTraits(Map<ResourceLocation, Boolean> traits) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.parse("modularshoot:tex"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(),
                traits,
                Map.of(),
                Map.of(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    private static GunDefinition gunWithNoVariants() {
        return gunWithTraits(Map.of());
    }

    private static PluginDefinition parsePlugin(String json) {
        return PluginDefinition.CODEC.decode(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(msg -> new AssertionError("Decode failed: " + msg))
                .getFirst();
    }

    private static PluginInstance instance(ResourceLocation pluginId) {
        return new PluginInstance(pluginId, UUID.randomUUID(),
                ResourceLocation.parse("modularshoot:type"), false);
    }

    private static GunData gunDataWithPlugins(List<ResourceLocation> pluginIds) {
        return new GunData(GUN_ID, UUID.randomUUID(),
                pluginIds.stream().map(ShootingEngineHotPathTest::instance).toList(),
                0, new CompoundTag());
    }

    private static ItemStack gunStackWith(GunData gunData) {
        ItemStack stack = new ItemStack(Items.STONE);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), gunData);
        return stack;
    }

    // ---- Test 1: pre-resolved gun definition is not re-looked up ----------

    @Test
    void computeTraitsWithResolvedGunDefinitionSkipsGunRegistryLookup() {
        // 枪械固有特性 auto_fire=true；插件 A 追加 silent=true 与 trait 合并。
        MappedRegistry<GunDefinition> gunRegistry = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        MappedRegistry<PluginDefinition> pluginRegistry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(gunRegistry, GUN_ID, gunWithTraits(Map.of(TRAIT_AUTO_FIRE, true)));
        Registry.register(pluginRegistry, PLUGIN_A,
                parsePlugin("{\"item_icon\":\"m:icon\",\"traits\":{\"modularshoot:silent\":true}}"));
        RegistryAccess raw = new RegistryAccess.ImmutableRegistryAccess(
                List.of(gunRegistry, pluginRegistry));
        CountingRegistryAccess access = new CountingRegistryAccess(raw);

        GunDefinition resolved = gunRegistry.getOptional(GUN_ID).orElseThrow();
        Map<ResourceLocation, Boolean> traits =
                org.yanbwe.modularshoot.plugin.TraitMergeService.computeTraits(
                        gunStackWith(gunDataWithPlugins(List.of(PLUGIN_A))), access, resolved);

        assertEquals(0, access.gunRegistryCalls.get(),
                "已解析的 GunDefinition 传入后不得再次查询 guns 注册表（重复解析被消除）");
        assertEquals(Boolean.TRUE, traits.get(TRAIT_AUTO_FIRE),
                "枪械固有特性仍合并入结果（行为不变）");
        assertEquals(Boolean.TRUE, traits.get(TRAIT_SILENT),
                "插件特性仍合并入结果（行为不变）");
    }

    @Test
    void computeTraitsWithoutPreResolvedDefinitionResolvesGunExactlyOnce() {
        MappedRegistry<GunDefinition> gunRegistry = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        MappedRegistry<PluginDefinition> pluginRegistry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(gunRegistry, GUN_ID, gunWithTraits(Map.of(TRAIT_AUTO_FIRE, true)));
        RegistryAccess raw = new RegistryAccess.ImmutableRegistryAccess(
                List.of(gunRegistry, pluginRegistry));
        CountingRegistryAccess access = new CountingRegistryAccess(raw);

        org.yanbwe.modularshoot.plugin.TraitMergeService.computeTraits(
                gunStackWith(gunDataWithPlugins(List.of())), access);

        assertEquals(1, access.gunRegistryCalls.get(),
                "未预解析的 2 参重载应恰好解析一次枪械定义");
    }

    // ---- Test 2: each plugin resolved once per pool build -----------------

    @Test
    void variantPoolResolvesEachInstalledPluginDefinitionExactlyOnce() {
        MappedRegistry<PluginDefinition> pluginRegistry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(pluginRegistry, PLUGIN_A,
                parsePlugin("{\"item_icon\":\"m:icon\",\"adds_variants\":{\"modularshoot:variant_a\":2.0}}"));
        Registry.register(pluginRegistry, PLUGIN_B,
                parsePlugin("{\"item_icon\":\"m:icon\",\"adds_variants\":{\"modularshoot:variant_b\":3.0}}"));
        RegistryAccess raw = new RegistryAccess.ImmutableRegistryAccess(List.of(pluginRegistry));
        CountingRegistryAccess access = new CountingRegistryAccess(raw);

        GunData gunData = gunDataWithPlugins(List.of(PLUGIN_A, PLUGIN_B));
        // 一次池构建：每个已安装插件只解析一次 PluginDefinition。任务 1.3 已移除
        // 跨发缓存（buildPool 每次射击都重新组装），因此 plugins 注册表视图只会为
        // 每个已安装插件各获取一次（getPlugin 内部），没有额外的"缓存弱键 token"
        // 获取。计数与真实行为一致：无额外硬编码。
        VariantPoolService.buildPool(access, gunWithNoVariants(), gunData);

        assertEquals(gunData.installedPlugins().size(), access.pluginRegistryCalls.get(),
                "组装变体池时每个已安装插件只应解析一次 PluginDefinition，且无多余的注册表视图获取");

        // 行为不变：两个插件的 adds_variants 都按声明合并进池（预览走同一 assemble 路径）。
        CountingRegistryAccess previewAccess = new CountingRegistryAccess(raw);
        List<VariantPoolService.PoolEntry> entries =
                VariantPoolService.previewPool(previewAccess, gunWithNoVariants(), gunData);
        assertEquals(2, entries.stream().filter(e -> !e.normalFallback()).count(),
                "两个插件的变体都应贡献候选");
        assertEquals(2.0, entries.stream().filter(e -> VARIANT_A.equals(e.variantId()))
                        .findFirst().orElseThrow().finalWeight(), 1e-9, "variant_a 权重来自插件 A");
        assertEquals(3.0, entries.stream().filter(e -> VARIANT_B.equals(e.variantId()))
                        .findFirst().orElseThrow().finalWeight(), 1e-9, "variant_b 权重来自插件 B");
    }

    // ---- Test 3: attribute_meta holder resolution cached per registry ----

    @Test
    void attributeMetaResolutionCachedPerRegistryInstance() {
        CountingAttributeMetaRegistry first = new CountingAttributeMetaRegistry();
        Registry.register(first, LOGICAL_ID, AttributeMeta.of(
                ResourceLocation.parse("minecraft:generic.attack_speed"), 2.0));
        RegistryAccess firstAccess = new RegistryAccess.ImmutableRegistryAccess(List.of(first));

        org.yanbwe.modularshoot.attribute.AttributeResolver.metaFor(firstAccess, LOGICAL_ID);
        org.yanbwe.modularshoot.attribute.AttributeResolver.metaFor(firstAccess, LOGICAL_ID);

        assertEquals(1, first.getCalls.get(),
                "相同 (RegistryAccess, logicalId) 的 holder 解析结果必须缓存，只访问底层注册表一次");

        // reload：新 Registry 实例须重新解析（弱引用键，不返回旧实例的陈旧结果）。
        CountingAttributeMetaRegistry second = new CountingAttributeMetaRegistry();
        AttributeMeta newMeta = AttributeMeta.of(
                ResourceLocation.parse("minecraft:generic.attack_speed"), 5.0);
        Registry.register(second, LOGICAL_ID, newMeta);
        RegistryAccess secondAccess = new RegistryAccess.ImmutableRegistryAccess(List.of(second));

        AttributeMeta resolved = org.yanbwe.modularshoot.attribute.AttributeResolver.metaFor(
                secondAccess, LOGICAL_ID);
        assertSame(newMeta, resolved, "reload 后必须返回新 Registry 实例解析出的元数据");
        assertEquals(1, second.getCalls.get(), "新 Registry 实例上第一次查询才会访问其底层注册表");
    }

    // ---- Test 4: ShootingEngine.fire gun-registry single-resolution seam ----

    @Test
    void gunDefinitionLookupSeamResolvesGunThroughRegistryExactlyOnce() {
        MappedRegistry<GunDefinition> gunRegistry = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        Registry.register(gunRegistry, GUN_ID, gunWithTraits(Map.of()));
        RegistryAccess raw = new RegistryAccess.ImmutableRegistryAccess(List.of(gunRegistry));
        CountingRegistryAccess access = new CountingRegistryAccess(raw);

        Optional<GunDefinition> resolved =
                ShootingEngine.lookupGunDefinition(access, GUN_ID);

        assertEquals(Optional.of(gunRegistry.getOptional(GUN_ID).orElseThrow()), resolved,
                "seam 应解析出枪械定义");
        assertEquals(1, access.gunRegistryCalls.get(),
                "lookupGunDefinition 一次调用必须只查询一次 guns 注册表（fire 的唯一 gun 解析入口）");
    }

    /**
     * 行为回归：模拟 fire 的解析顺序（先经 seam 解析定义，再把同一实例传入特性合并）。
     * 整条路径对 {@code guns} 注册表只允许一次查询；重复解析或合并阶段回查都会让计数变成 2。
     */
    @Test
    void firePathResolvesGunDefinitionOnceAcrossLookupAndTraitMerge() {
        MappedRegistry<GunDefinition> gunRegistry = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        MappedRegistry<PluginDefinition> pluginRegistry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(gunRegistry, GUN_ID, gunWithTraits(Map.of(TRAIT_AUTO_FIRE, true)));
        Registry.register(pluginRegistry, PLUGIN_A,
                parsePlugin("{\"item_icon\":\"m:icon\",\"traits\":{\"modularshoot:silent\":true}}"));
        RegistryAccess raw = new RegistryAccess.ImmutableRegistryAccess(
                List.of(gunRegistry, pluginRegistry));
        CountingRegistryAccess access = new CountingRegistryAccess(raw);

        Optional<GunDefinition> resolved = ShootingEngine.lookupGunDefinition(access, GUN_ID);
        assertEquals(1, access.gunRegistryCalls.get(), "解析入口应只查询一次 guns 注册表");
        Map<ResourceLocation, Boolean> traits = org.yanbwe.modularshoot.plugin.TraitMergeService.computeTraits(
                gunStackWith(gunDataWithPlugins(List.of(PLUGIN_A))), access, resolved.orElseThrow());

        assertEquals(1, access.gunRegistryCalls.get(),
                "解析与合并整条 fire 路径必须只查询一次 guns 注册表（预解析定义不得被回查）");
        assertEquals(Boolean.TRUE, traits.get(TRAIT_AUTO_FIRE), "枪械固有特性仍合并入结果");
        assertEquals(Boolean.TRUE, traits.get(TRAIT_SILENT), "插件特性仍合并入结果");
    }
}
