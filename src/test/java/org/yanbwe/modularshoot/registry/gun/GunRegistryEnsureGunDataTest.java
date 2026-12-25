package org.yanbwe.modularshoot.registry.gun;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.support.TestItems;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link GunRegistry#ensureGunData} — the lazy
 * {@code gun_data} attachment for bound guns (设计规格 物品绑定系统 §5.2).
 *
 * <p>共享夹具 {@link TestRegistryAccess} 在无头 JUnit 中按真实资源位置注册组件，
 * 绑定失败会直接抛出带初始化步骤的异常，不再静默跳过。每个用例使用
 * {@link TestItems} 分配的不同原版物品与独立绑定键，避免共享静态绑定表互相污染。</p>
 */
class GunRegistryEnsureGunDataTest {

    private static final RegistryAccess EMPTY = RegistryAccess.EMPTY;

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    private static ResourceLocation itemId(ItemStack stack) {
        return stack.getItemHolder().unwrapKey().map(ResourceKey::location).orElseThrow();
    }

    /** 为一张新的原版物品栈注册独立绑定并返回该栈。 */
    private static ItemStack newGunBoundStack(ResourceLocation gunId) {
        ItemStack stack = new ItemStack(TestItems.next());
        GunItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_gun_binding_" + UUID.randomUUID()),
                new GunItemBinding(itemId(stack), gunId));
        return stack;
    }

    // ---- ensureGunData ----------------------------------------------------

    @Test
    void ensuresGunDataOnBoundStack() {
        ResourceLocation gunId = ResourceLocation.parse("mypack:bound_rifle_" + UUID.randomUUID());
        ItemStack stack = newGunBoundStack(gunId);

        GunRegistry.ensureGunData(stack, EMPTY);

        GunData data = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(data, "绑定枪械附加后必须携带 gun_data 组件");
        assertEquals(gunId, data.gunId());
        assertTrue(data.installedPlugins().isEmpty(), "新附加的插件列表必须为空");
        assertEquals(0, data.modifierVersion(), "新附加的 modifierVersion 必须为 0");
        assertNotNull(data.gunInstanceUuid(), "新附加的实例 UUID 必须非空");
    }

    @Test
    void idempotent() {
        ItemStack stack = newGunBoundStack(
                ResourceLocation.parse("mypack:bound_rifle_" + UUID.randomUUID()));

        GunRegistry.ensureGunData(stack, EMPTY);
        GunData first = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(first);

        GunRegistry.ensureGunData(stack, EMPTY);
        GunData second = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertEquals(first.gunInstanceUuid(), second.gunInstanceUuid(),
                "重复调用不得重新生成实例 UUID");
        assertEquals(first, second, "重复调用后组件必须完全不变");
        assertTrue(second.installedPlugins().isEmpty(), "重复调用后插件列表仍为空");
    }

    @Test
    void noOpOnUnboundStack() {
        ItemStack stack = new ItemStack(TestItems.next());

        assertDoesNotThrow(() -> GunRegistry.ensureGunData(stack, EMPTY));

        assertFalse(stack.has(ModularShootDataComponents.GUN_DATA.get()),
                "未绑定物品不得被附加 gun_data");
    }

    @Test
    void noOpOnComponentStack() {
        ItemStack stack = new ItemStack(TestItems.next());
        GunData original = GunData.create(
                ResourceLocation.parse("mypack:existing_gun_" + UUID.randomUUID()),
                UUID.randomUUID());
        stack.set(ModularShootDataComponents.GUN_DATA.get(), original);

        GunRegistry.ensureGunData(stack, EMPTY);

        GunData after = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertEquals(original, after,
                "已携带 gun_data 的栈必须保持组件不变（uuid 与 gunId 不变）");
    }
}