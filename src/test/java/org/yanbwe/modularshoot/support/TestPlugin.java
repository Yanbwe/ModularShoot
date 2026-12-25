package org.yanbwe.modularshoot.support;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

/**
 * 测试用插件夹具：持有 id 与 {@link PluginDefinition}，可写入
 * {@link TestRegistryAccess}，并构造携带 {@code plugin_data} 组件的物品堆。
 */
public final class TestPlugin {

    private static final ResourceLocation DEFAULT_ICON =
            ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "textures/plugin/test_plugin");

    private final ResourceLocation id;
    private final PluginDefinition definition;

    private TestPlugin(ResourceLocation id, PluginDefinition definition) {
        this.id = Objects.requireNonNull(id, "id");
        this.definition = Objects.requireNonNull(definition, "definition");
    }

    /** 用唯一的 {@code modularshoot:test_plugin_<name>_<suffix>} id 创建默认插件。 */
    public static TestPlugin create(String name) {
        return create(uniqueId(name));
    }

    /** 用指定 id 与默认定义创建插件。 */
    public static TestPlugin create(ResourceLocation id) {
        return create(id, defaultDefinition());
    }

    public static TestPlugin create(ResourceLocation id, PluginDefinition definition) {
        return new TestPlugin(id, definition);
    }

    /** 默认定义：空标签、优先级 0、空修饰符/特性表。 */
    public static PluginDefinition defaultDefinition() {
        return definition(List.of(), 0, List.of(), Map.of());
    }

    /** 带标签、优先级、修饰符与特性表的定义，其余字段取默认值。 */
    public static PluginDefinition definition(List<ResourceLocation> tags, int priority,
                                              List<PluginModifier> modifiers,
                                              Map<ResourceLocation, Boolean> traits) {
        return new PluginDefinition(
                List.copyOf(tags),
                priority,
                DEFAULT_ICON,
                TextureScaleMode.AUTO,
                List.copyOf(modifiers),
                Map.copyOf(traits),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    public ResourceLocation id() {
        return id;
    }

    public PluginDefinition definition() {
        return definition;
    }

    /** 返回同 id、替换定义后的新夹具实例。 */
    public TestPlugin withDefinition(PluginDefinition replacement) {
        return new TestPlugin(id, replacement);
    }

    /** 将本插件定义注册进给定测试注册表的 {@code modularshoot:plugins}。 */
    public TestPlugin register(TestRegistryAccess access) {
        Objects.requireNonNull(access, "access");
        access.register(ModularShootRegistries.PLUGINS_KEY, id, definition);
        return this;
    }

    /** 构造一个带 {@code plugin_data} 的默认物品堆。 */
    public ItemStack stack() {
        return stack(Items.STICK, 1);
    }

    /** 构造指定数量的插件堆。 */
    public ItemStack stack(int count) {
        return stack(Items.STICK, count);
    }

    /** 构造使用指定物品的单个插件堆。 */
    public ItemStack stack(Item item) {
        return stack(item, 1);
    }

    /** 构造使用指定物品与数量的插件堆。 */
    public ItemStack stack(Item item, int count) {
        Objects.requireNonNull(item, "item");
        TestRegistryAccess.ensureComponentsRegistered();
        ItemStack stack = new ItemStack(item, count);
        stack.set(ModularShootDataComponents.PLUGIN_DATA.get(), new PluginData(id));
        return stack;
    }

    private static ResourceLocation uniqueId(String name) {
        String safe = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
        if (safe.isEmpty()) {
            safe = "fixture";
        }
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID,
                "test_plugin_" + safe + "_" + suffix);
    }
}
