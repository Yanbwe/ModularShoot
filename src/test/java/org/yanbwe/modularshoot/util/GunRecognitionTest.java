package org.yanbwe.modularshoot.util;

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
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.support.TestItems;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBindingRegistry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Behavior test for {@link GunRecognition} — the extracted dual-channel
 * gun/plugin recognition core (设计规格 物品绑定系统 §4.1, Task 6.1). Guards that
 * the logic moved out of {@code ModularShootAPI} still behaves identically:
 * component channel first, binding channel as fallback, degraded overloads
 * staying blind to datapack bindings.
 */
class GunRecognitionTest {

    private static final RegistryAccess EMPTY = RegistryAccess.EMPTY;

    // ---- Environment bootstrap (bridge of ModularShootAPIItemBindingTest) -

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    // ---- Helpers ---------------------------------------------------------


    private static ResourceLocation itemId(ItemStack stack) {
        return stack.getItemHolder().unwrapKey().map(ResourceKey::location).orElseThrow();
    }

    private static ItemStack newGunBoundStack(ResourceLocation gunId) {
        ItemStack stack = new ItemStack(TestItems.next());
        GunItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_gun_binding_" + UUID.randomUUID()),
                new GunItemBinding(itemId(stack), gunId));
        return stack;
    }

    private static ItemStack newPluginBoundStack(ResourceLocation pluginId) {
        ItemStack stack = new ItemStack(TestItems.next());
        PluginItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_plugin_binding_" + UUID.randomUUID()),
                new PluginItemBinding(itemId(stack), pluginId));
        return stack;
    }

    // ---- Gun recognition -------------------------------------------------

    @Test
    void isGunComponentChannel() {
        ItemStack stack = new ItemStack(TestItems.next());
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                GunData.create(ResourceLocation.parse("mypack:rifle"), UUID.randomUUID()));
        assertTrue(GunRecognition.isGun(stack, EMPTY));
    }

    @Test
    void isGunBindingChannelJavaApi() {
        ItemStack stack = newGunBoundStack(ResourceLocation.parse("mypack:sword_rifle"));
        assertTrue(GunRecognition.isGun(stack, EMPTY));
    }

    @Test
    void isGunNoComponentNoBindingIsFalse() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertFalse(GunRecognition.isGun(stack, EMPTY));
    }

    @Test
    void resolveGunIdComponentChannelTakesPriorityOverBinding() {
        ItemStack stack = new ItemStack(TestItems.next());
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                GunData.create(ResourceLocation.parse("mypack:component_gun"), UUID.randomUUID()));
        GunItemBindingRegistry.registerBinding(
                ResourceLocation.parse("mypack:test_priority_binding_" + UUID.randomUUID()),
                new GunItemBinding(itemId(stack), ResourceLocation.parse("mypack:bound_gun")));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:component_gun")),
                GunRecognition.resolveGunId(stack, EMPTY));
    }

    @Test
    void resolveGunIdBindingChannel() {
        ItemStack stack = newGunBoundStack(ResourceLocation.parse("mypack:sword_rifle"));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:sword_rifle")),
                GunRecognition.resolveGunId(stack, EMPTY));
    }

    @Test
    void resolveGunIdEmptyWhenUnbound() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(GunRecognition.resolveGunId(stack, EMPTY).isEmpty());
    }

    @Test
    void degradedOverloadSeesJavaApiBindings() {
        ItemStack bound = newGunBoundStack(ResourceLocation.parse("mypack:sword_rifle"));
        assertTrue(GunRecognition.isGun(bound));
        ItemStack unbound = new ItemStack(TestItems.next());
        assertFalse(GunRecognition.isGun(unbound));
    }

    // ---- Plugin recognition ----------------------------------------------

    @Test
    void isPluginComponentChannel() {
        ItemStack stack = new ItemStack(TestItems.next());
        stack.set(ModularShootDataComponents.PLUGIN_DATA.get(),
                new PluginData(ResourceLocation.parse("mypack:light_plugin")));
        assertTrue(GunRecognition.isPlugin(stack, EMPTY));
    }

    @Test
    void isPluginBindingChannelJavaApi() {
        ItemStack stack = newPluginBoundStack(ResourceLocation.parse("mypack:light_plugin"));
        assertTrue(GunRecognition.isPlugin(stack, EMPTY));
    }

    @Test
    void isPluginNoComponentNoBindingIsFalse() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertFalse(GunRecognition.isPlugin(stack, EMPTY));
    }

    @Test
    void resolvePluginIdBindingChannel() {
        ItemStack stack = newPluginBoundStack(ResourceLocation.parse("mypack:light_plugin"));
        assertEquals(Optional.of(ResourceLocation.parse("mypack:light_plugin")),
                GunRecognition.resolvePluginId(stack, EMPTY));
    }

    @Test
    void resolvePluginIdEmptyWhenUnbound() {
        ItemStack stack = new ItemStack(TestItems.next());
        assertTrue(GunRecognition.resolvePluginId(stack, EMPTY).isEmpty());
    }

    @Test
    void degradedPluginOverloadSeesJavaApiBindings() {
        ItemStack bound = newPluginBoundStack(ResourceLocation.parse("mypack:light_plugin"));
        assertTrue(GunRecognition.isPlugin(bound));
    }
}
