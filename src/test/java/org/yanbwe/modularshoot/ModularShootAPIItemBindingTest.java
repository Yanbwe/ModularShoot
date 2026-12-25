package org.yanbwe.modularshoot;

import org.yanbwe.modularshoot.api.ModularShootAPI;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.support.TestItems;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.registry.gun.AttributeMount;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBindingRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 物品绑定 API 行为测试：组件通道优先于绑定回退，绑定注册/注销即时反映到识别结果。
 *
 * <p>无头环境由 {@link TestRegistryAccess} 统一初始化并按真实资源位置注册数据组件与框架物品；
 * 绑定失败直接抛出带初始化步骤的异常，不再以假设失败跳过。
 * 每个用例经 {@link TestItems} 分配独立原版物品与独立绑定键，不写入全局物品注册表，
 * 也不依赖其他测试类留下的绑定。</p>
 */
class ModularShootAPIItemBindingTest {

    private static final RegistryAccess EMPTY = RegistryAccess.EMPTY;

    // ---- Environment bootstrap (probe-verified) -------------------------

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    // ---- Helpers ---------------------------------------------------------


    private static ResourceLocation itemId(ItemStack stack) {
        return stack.getItemHolder().unwrapKey().map(ResourceKey::location).orElseThrow();
    }

    /** Registers a unique gun binding and returns the bound item stack. */
    private static ItemStack newGunBoundStack(String discriminator, ResourceLocation gunId) {
        ItemStack stack = new ItemStack(TestItems.next());
        GunItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_gun_binding_" + UUID.randomUUID()),
                new GunItemBinding(itemId(stack), gunId));
        return stack;
    }

    /** Registers a unique plugin binding and returns the bound item stack. */
    private static ItemStack newPluginBoundStack(String discriminator, ResourceLocation pluginId) {
        ItemStack stack = new ItemStack(TestItems.next());
        PluginItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_plugin_binding_" + UUID.randomUUID()),
                new PluginItemBinding(itemId(stack), pluginId));
        return stack;
    }

    private static ItemStack stackWithGunData(ResourceLocation gunId) {
        ItemStack stack = new ItemStack(TestItems.next());
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                GunData.create(gunId, UUID.randomUUID()));
        return stack;
    }

    private static ItemStack stackWithPluginData(ResourceLocation pluginId) {
        ItemStack stack = new ItemStack(TestItems.next());
        stack.set(ModularShootDataComponents.PLUGIN_DATA.get(), new PluginData(pluginId));
        return stack;
    }

    // ---- Component channel (degraded to skip when the holder bind fails) --

    @Test
    void componentChannelIsGun() {
        ItemStack stack = stackWithGunData(ResourceLocation.parse("mypack:rifle"));
        assertTrue(ModularShootAPI.isGun(stack, EMPTY));
    }

    @Test
    void componentChannelIsPlugin() {
        ItemStack stack = stackWithPluginData(ResourceLocation.parse("mypack:rifle_plugin"));
        assertTrue(ModularShootAPI.isPlugin(stack, EMPTY));
    }

    @Test
    void resolveGunIdComponentChannelTakesPriorityOverBinding() {
        // Component id differs from the binding id: the component channel must win.
        ItemStack stack = stackWithGunData(ResourceLocation.parse("mypack:component_gun"));
        GunItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_priority_binding_" + UUID.randomUUID()),
                new GunItemBinding(itemId(stack), ResourceLocation.parse("mypack:bound_gun")));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:component_gun")),
                ModularShootAPI.resolveGunId(stack, EMPTY));
    }

    @Test
    void resolvePluginIdComponentChannel() {
        ItemStack stack = stackWithPluginData(ResourceLocation.parse("mypack:component_plugin"));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:component_plugin")),
                ModularShootAPI.resolvePluginId(stack, EMPTY));
    }

    @Test
    void getGunDataReadsComponentWithoutItemIdCheck() {
        // A bound/vanilla item is not a modularshoot:gun item; after the
        // precheck removal the component is read directly (绑定枪械附加组件前
        // 返回 empty 属预期，见 §4.2).
        ItemStack stack = stackWithGunData(ResourceLocation.parse("mypack:sword_rifle"));
        assertTrue(ModularShootAPI.getGunData(stack).isPresent());
        assertEquals(ResourceLocation.parse("mypack:sword_rifle"),
                ModularShootAPI.getGunData(stack).orElseThrow().gunId());
    }

    @Test
    void getPluginDataReadsComponentWithoutItemIdCheck() {
        ItemStack stack = stackWithPluginData(ResourceLocation.parse("mypack:light_plugin"));
        assertTrue(ModularShootAPI.getPluginData(stack).isPresent());
        assertEquals(ResourceLocation.parse("mypack:light_plugin"),
                ModularShootAPI.getPluginData(stack).orElseThrow().pluginId());
    }

    // ---- Binding channel (Java API) --------------------------------------

    @Test
    void bindingChannelJavaApiIsGun() {
        ItemStack stack = newGunBoundStack(
                "gun_bind", ResourceLocation.parse("mypack:sword_rifle"));
        assertTrue(ModularShootAPI.isGun(stack, EMPTY));
    }

    @Test
    void bindingChannelJavaApiIsPlugin() {
        ItemStack stack = newPluginBoundStack(
                "plugin_bind", ResourceLocation.parse("mypack:light_plugin"));
        assertTrue(ModularShootAPI.isPlugin(stack, EMPTY));
    }

    @Test
    void noComponentNoBindingIsNotGun() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertFalse(ModularShootAPI.isGun(stack, EMPTY));
    }

    @Test
    void noComponentNoBindingIsNotPlugin() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertFalse(ModularShootAPI.isPlugin(stack, EMPTY));
    }

    @Test
    void resolveGunIdBindingChannel() {
        ItemStack stack = newGunBoundStack(
                "gun_resolve", ResourceLocation.parse("mypack:sword_rifle"));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:sword_rifle")),
                ModularShootAPI.resolveGunId(stack, EMPTY));
    }

    @Test
    void resolveGunIdEmptyWhenUnbound() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(ModularShootAPI.resolveGunId(stack, EMPTY).isEmpty());
    }

    @Test
    void resolvePluginIdBindingChannel() {
        ItemStack stack = newPluginBoundStack(
                "plugin_resolve", ResourceLocation.parse("mypack:light_plugin"));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:light_plugin")),
                ModularShootAPI.resolvePluginId(stack, EMPTY));
    }

    @Test
    void resolvePluginIdEmptyWhenUnbound() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(ModularShootAPI.resolvePluginId(stack, EMPTY).isEmpty());
    }

    @Test
    void getGunDataEmptyWithoutComponent() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(ModularShootAPI.getGunData(stack).isEmpty());
    }

    @Test
    void getPluginDataEmptyWithoutComponent() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(ModularShootAPI.getPluginData(stack).isEmpty());
    }

    // ---- Degraded overloads (no RegistryAccess) --------------------------

    /**
     * The degraded overloads ({@link ModularShootAPI#isGun(ItemStack)} /
     * {@link ModularShootAPI#isPlugin(ItemStack)}) see Java-API bindings
     * while staying blind to datapack bindings: they query with
     * {@link RegistryAccess#EMPTY}, which never contains the datapack
     * registries (设计规格 物品绑定系统 §4.1).
     */
    @Test
    void degradedOverloadSeesJavaApiBindings() {
        // Java-API binding is visible to the degraded overload...
        ItemStack bound = newGunBoundStack(
                "degraded", ResourceLocation.parse("mypack:sword_rifle"));
        assertTrue(ModularShootAPI.isGun(bound));
        // ...and an unbound item is not a gun (datapack entries cannot exist
        // with the EMPTY registry view used by the degraded overload).
        ItemStack unbound = new ItemStack(TestItems.next());
        assertFalse(ModularShootAPI.isGun(unbound));
        assertFalse(ModularShootAPI.isPlugin(unbound));
    }

    @Test
    void degradedOverloadIgnoresDatapackPluginSymmetric() {
        ItemStack bound = newPluginBoundStack(
                "degraded_plugin", ResourceLocation.parse("mypack:light_plugin"));
        assertTrue(ModularShootAPI.isPlugin(bound));
    }

    // ---- WP-02 binding registration contract -----------------------------

    @Test
    void registerGunItemRejectsAirUnregisteredItemsAndUnknownIds() {
        ResourceLocation gunId = ResourceLocation.fromNamespaceAndPath("mypack", "binding_" + UUID.randomUUID());
        Item unregistered = new Item(new Item.Properties());
        Item registered = TestItems.next();
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerGunItem(Items.AIR, gunId));
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerGunItem(unregistered, gunId));
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerGunItem(registered, gunId));
        assertFalse(GunItemBindingRegistry.getJavaApiBindings().containsKey(BuiltInRegistries.ITEM.getKey(registered)));
        assertFalse(GunItemBindingRegistry.getJavaApiBindings().containsKey(ResourceLocation.withDefaultNamespace("air")));
    }

    @Test
    void registerGunItemBindsAfterRegistrationAndHandleUnregisters() {
        ResourceLocation gunId = ResourceLocation.fromNamespaceAndPath("mypack", "binding_" + UUID.randomUUID());
        Item item = TestItems.next();
        GunDefinition definition = new GunDefinition(Optional.empty(), ResourceLocation.parse("modularshoot:item/test"),
                Optional.empty(), ShootTextureMode.PER_SHOT, TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(), Map.of(), Optional.empty(), Map.of(), Map.of(),
                Optional.empty(), AttributeMount.ITEM);
        RegistrationHandle gun = ModularShootAPI.registerGun(gunId, definition);
        try {
            RegistrationHandle binding = ModularShootAPI.registerGunItem(item, gunId);
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(item);
            try {
                assertEquals(gunId, GunItemBindingRegistry.getJavaApiBindings().get(itemId).gunId());
                assertTrue(ModularShootAPI.isGun(new ItemStack(item), EMPTY));
            } finally {
                binding.unregister();
            }
            assertFalse(GunItemBindingRegistry.getJavaApiBindings().containsKey(itemId));
            assertFalse(ModularShootAPI.isGun(new ItemStack(item), EMPTY));
        } finally {
            gun.unregister();
        }
    }

    @Test
    void registerPluginItemRejectsAirAndUnknownId() {
        ResourceLocation pluginId = ResourceLocation.fromNamespaceAndPath("mypack", "binding_plugin_" + UUID.randomUUID());
        Item registered = TestItems.next();
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerPluginItem(Items.AIR, pluginId));
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerPluginItem(new Item(new Item.Properties()), pluginId));
        assertThrows(IllegalArgumentException.class, () -> ModularShootAPI.registerPluginItem(registered, pluginId));
        assertFalse(PluginItemBindingRegistry.getJavaApiBindings().containsKey(BuiltInRegistries.ITEM.getKey(registered)));
    }
}
