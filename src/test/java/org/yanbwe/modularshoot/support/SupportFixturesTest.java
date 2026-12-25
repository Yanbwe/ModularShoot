package org.yanbwe.modularshoot.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;

/**
 * 验证共享测试夹具自身可用：注册表齐全、组件可绑定、枪械/插件堆可被 API 识别、
 * 玩家桩暴露注入的注册表访问器。
 */
class SupportFixturesTest {

    @Test
    void registryAccessProvidesVanillaAndAllFrameworkRegistries() {
        TestRegistryAccess access = TestRegistryAccess.create();
        assertNotNull(access.registry(Registries.ITEM).orElse(null));
        assertNotNull(access.registry(Registries.DAMAGE_TYPE).orElse(null));
        assertSame(access.guns(), access.registry(ModularShootRegistries.GUNS_KEY).orElseThrow());
        assertSame(access.plugins(), access.registry(ModularShootRegistries.PLUGINS_KEY).orElseThrow());
        assertSame(access.pluginTypes(), access.registry(ModularShootRegistries.PLUGIN_TYPES_KEY).orElseThrow());
        assertSame(access.traits(), access.registry(ModularShootRegistries.TRAITS_KEY).orElseThrow());
        assertSame(access.states(), access.registry(ModularShootRegistries.STATES_KEY).orElseThrow());
        assertSame(access.attributeMeta(), access.registry(ModularShootRegistries.ATTRIBUTE_META_KEY).orElseThrow());
        assertSame(access.variants(), access.registry(ModularShootRegistries.VARIANTS_KEY).orElseThrow());
        assertSame(access.gunItems(), access.registry(ModularShootRegistries.GUN_ITEMS_KEY).orElseThrow());
        assertSame(access.pluginItems(), access.registry(ModularShootRegistries.PLUGIN_ITEMS_KEY).orElseThrow());
        assertSame(access.shooters(), access.registry(ModularShootRegistries.SHOOTERS_KEY).orElseThrow());
        assertNotSame(access.guns(), TestRegistryAccess.create().guns());
    }

    @Test
    void gunFixtureRegistersDefinitionAndBuildsRecognizedStack() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation hitDamage = ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "hit_damage");
        TestGun gun = TestGun.create(
                        ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "fixture_rifle"),
                        TestGun.definition(Map.of(hitDamage, 7.5), Map.of(), Map.of()))
                .register(access);
        assertSame(gun.definition(), access.guns().get(gun.id()));
        assertEquals(7.5, gun.definition().stats().get(hitDamage));
        assertNotEquals(TestGun.create("rifle").id(), TestGun.create("rifle").id());

        ItemStack first = gun.stack();
        GunData data = first.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(data);
        assertEquals(gun.id(), data.gunId());
        assertEquals(gun.id(), ModularShootAPI.getGunData(first).orElseThrow().gunId());
        assertEquals(gun.id(), ModularShootAPI.getGunId(first).orElseThrow());
        assertTrue(ModularShootAPI.isGun(first));
        assertTrue(ModularShootAPI.isGun(first, access));

        ItemStack second = gun.stack();
        GunData secondData = second.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(secondData);
        assertNotEquals(data.gunInstanceUuid(), secondData.gunInstanceUuid());
        assertEquals(gun.id(), secondData.gunId());
    }

    @Test
    void pluginFixtureRegistersDefinitionAndBuildsRecognizedStack() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation tag = ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "barrel");
        PluginModifier modifier = new PluginModifier(
                ResourceLocation.parse("modularshoot:fire_rate"), PluginModifier.Operation.ADD, 0.25);
        TestPlugin plugin = TestPlugin.create(
                        ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "fixture_plugin"),
                        TestPlugin.definition(List.of(tag), 5, List.of(modifier), Map.of()))
                .register(access);
        assertSame(plugin.definition(), access.plugins().get(plugin.id()));
        assertEquals(1, plugin.definition().modifiers().size());
        assertNotEquals(TestPlugin.create("scope").id(), TestPlugin.create("scope").id());

        ItemStack stack = plugin.stack(2);
        assertEquals(2, stack.getCount());
        PluginData data = stack.get(ModularShootDataComponents.PLUGIN_DATA.get());
        assertNotNull(data);
        assertEquals(plugin.id(), data.pluginId());
        assertEquals(plugin.id(), ModularShootAPI.getPluginData(stack).orElseThrow().pluginId());
        assertEquals(plugin.id(), ModularShootAPI.getPluginId(stack).orElseThrow());
        assertTrue(ModularShootAPI.isPlugin(stack));
        assertTrue(ModularShootAPI.isPlugin(stack, access));
    }

    @Test
    void playerFixtureExposesIdentityAndInjectedRegistryAccess() {
        TestRegistryAccess access = TestRegistryAccess.create();
        UUID id = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
        Player player = TestPlayer.create(access, id, "fixture_player");
        assertEquals(id, player.getUUID());
        assertEquals("fixture_player", player.getGameProfile().getName());
        assertSame(access, player.level().registryAccess());
        assertSame(access, player.registryAccess());
        assertFalse(player.isSpectator());
        assertFalse(player.isCreative());
        assertEquals(Registries.ITEM, player.registryAccess().registry(Registries.ITEM).orElseThrow().key());
        assertNotNull(TestPlayer.create());
    }

    @Test
    void frameworkRegistriesAreIndependentMutableViews() {
        TestRegistryAccess first = TestRegistryAccess.create();
        TestRegistryAccess second = TestRegistryAccess.create();
        TestGun gun = TestGun.create("isolated").register(first);
        assertSame(gun.definition(), first.guns().get(gun.id()));
        assertFalse(second.guns().containsKey(gun.id()));
    }
}
