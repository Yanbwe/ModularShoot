package org.yanbwe.modularshoot.support;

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
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

/**
 * 测试用枪械夹具：持有 id 与 {@link GunDefinition}，可写入
 * {@link TestRegistryAccess}，并构造携带 {@code gun_data} 组件的物品堆。
 */
public final class TestGun {

    private static final ResourceLocation DEFAULT_TEXTURE =
            ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "textures/gun/test_gun");

    private final ResourceLocation id;
    private final GunDefinition definition;

    private TestGun(ResourceLocation id, GunDefinition definition) {
        this.id = Objects.requireNonNull(id, "id");
        this.definition = Objects.requireNonNull(definition, "definition");
    }

    /** 用唯一的 {@code modularshoot:test_gun_<name>_<suffix>} id 创建默认枪械。 */
    public static TestGun create(String name) {
        return create(uniqueId(name));
    }

    /** 用指定 id 与默认定义创建枪械。 */
    public static TestGun create(ResourceLocation id) {
        return create(id, defaultDefinition());
    }

    public static TestGun create(ResourceLocation id, GunDefinition definition) {
        return new TestGun(id, definition);
    }

    /** 默认定义：空名称、占位贴图、空属性/特性/槽位表。 */
    public static GunDefinition defaultDefinition() {
        return definition(Map.of(), Map.of(), Map.of());
    }

    /** 带基础 stats / traits / slots 的定义，其余字段取默认值。 */
    public static GunDefinition definition(Map<ResourceLocation, Double> stats,
                                           Map<ResourceLocation, Boolean> traits,
                                           Map<ResourceLocation, Integer> slots) {
        return new GunDefinition(
                Optional.empty(),
                DEFAULT_TEXTURE,
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.copyOf(stats),
                Map.copyOf(traits),
                Map.copyOf(slots),
                Map.of(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    public ResourceLocation id() {
        return id;
    }

    public GunDefinition definition() {
        return definition;
    }

    /** 返回同 id、替换定义后的新夹具实例。 */
    public TestGun withDefinition(GunDefinition replacement) {
        return new TestGun(id, replacement);
    }

    /** 将本枪械定义注册进给定测试注册表的 {@code modularshoot:guns}。 */
    public TestGun register(TestRegistryAccess access) {
        Objects.requireNonNull(access, "access");
        access.register(ModularShootRegistries.GUNS_KEY, id, definition);
        return this;
    }

    /** 构造一把带新实例 UUID、携带 {@code gun_data} 的默认物品堆。 */
    public ItemStack stack() {
        return stack(Items.STICK);
    }

    /** 构造一把带指定实例 UUID 的默认物品堆。 */
    public ItemStack stack(UUID instanceUuid) {
        return stack(Items.STICK, instanceUuid);
    }

    /** 构造一把使用指定物品、带新实例 UUID 的枪械堆。 */
    public ItemStack stack(Item item) {
        return stack(item, UUID.randomUUID());
    }

    /** 构造一把使用指定物品与实例 UUID、携带 {@code gun_data} 的枪械堆。 */
    public ItemStack stack(Item item, UUID instanceUuid) {
        Objects.requireNonNull(item, "item");
        Objects.requireNonNull(instanceUuid, "instanceUuid");
        TestRegistryAccess.ensureComponentsRegistered();
        ItemStack stack = new ItemStack(item);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), GunData.create(id, instanceUuid));
        return stack;
    }

    private static ResourceLocation uniqueId(String name) {
        String safe = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
        if (safe.isEmpty()) {
            safe = "fixture";
        }
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        return ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID,
                "test_gun_" + safe + "_" + suffix);
    }
}
