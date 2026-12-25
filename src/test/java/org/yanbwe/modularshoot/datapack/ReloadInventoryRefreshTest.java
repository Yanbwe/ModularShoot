package org.yanbwe.modularshoot.datapack;

import com.mojang.serialization.Lifecycle;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import org.yanbwe.modularshoot.support.TestRegistryAccess;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.datapack.ReloadBehaviorHandler;
import org.yanbwe.modularshoot.network.GunSyncService;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TDD tests for 阶段 5 / 任务 5.2 — Reload 在线玩家刷新缓存.
 *
 * <p>Before the optimisation, {@code ReloadBehaviorHandler.refreshGunsInInventory}
 * recomputed {@link AttributeModifierService#computeAllModifiers} for every gun
 * stack, and each such call re-iterated the whole {@code attribute_meta} registry
 * (plus the plugins registry). Two online players holding two copies of the same
 * gun therefore caused the full table to be traversed twice. These tests pin
 * the behaviours introduced by task 5.2 plus the code-review fixes:</p>
 * <ol>
 *   <li><b>Full table computed once per gun config per registry instance.</b>
 *       {@code computeAllModifiers} caches the result keyed by
 *       {@code (attribute_meta 实例, GunDefinition, gunId, modifierVersion,
 *       有序 pluginId 列表)} and weak-keyed by the {@code plugins}
 *       {@link Registry} instance (reusing the {@link org.yanbwe.modularshoot.registry.RegistryKeyedCache}
 *       pattern), so a second refresh of an identical gun config hits the
 *       cache instead of re-iterating the table. The key does <em>not</em>
 *       contain the full {@code PluginInstance} (whose per-gun
 *       {@code instanceUuid}s would fragment the cache across otherwise
 *       identical guns). Because the key includes {@code modifierVersion}, a
 *       plugin install/uninstall/lock (which increments the version)
 *       recomputes.</li>
 *   <li><b>Reload never serves stale results.</b> A {@code /reload} swaps in
 *       brand-new registry instances, which are cache misses; the cached value
 *       from the old instance is never returned.</li>
 *   <li><b>Merged inventory-refresh path.</b> Both the reload path
 *       ({@link ReloadBehaviorHandler}) and the login path
 *       ({@link org.yanbwe.modularshoot.network.GunSyncService}) now share a
 *       single implementation,
 *       {@link AttributeModifierService#refreshGunModifiersInInventory}, which
 *       refreshes every gun stack in the main inventory and offhand and
 *       silently skips non-gun stacks — so the two refresh paths behave
 *       identically (合并后行为一致).</li>
 * </ol>
 *
 * <p>Registry traversal is observed through {@link CountingRegistry}, a thin
 * {@link MappedRegistry} subclass that counts {@code entrySet()} invocations
 * (the "full table" scan in {@code AttributeModifierService.addBaseModifiers}),
 * with no mocking. Same JUnit bridge as the other datapack/plugin tests:
 * FML shim + vanilla bootstrap + a reflection-bound {@code GUN_DATA} holder for
 * headless {@link ItemStack} reads.</p>
 */
class ReloadInventoryRefreshTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:test_gun");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation PLUGIN_ID = ResourceLocation.parse("modularshoot:test_plugin");

    static {
        TestRegistryAccess.create();
        TestRegistryAccess.ensureComponentsRegistered();
    }

    // ──────────────── 1. Same gun config does not re-iterate the full table ────────────────

    // ──────────────── Test infrastructure ────────────────

    private static GunDefinition gunDef() {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(HIT_DAMAGE, 5.0),   // declared base: 5.0 (beats the meta default)
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    /** Gun declaring no stats, so the {@code attribute_meta} default drives the base value. */
    private static GunDefinition gunDefWithoutStats() {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.parse("modularshoot:textures/gun/base.png"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    private static PluginDefinition pluginDef() {
        return new PluginDefinition(
                List.of(),
                0,
                ResourceLocation.parse("modularshoot:textures/plugin/icon.png"),
                TextureScaleMode.AUTO,
                List.of(new PluginModifier(ATTACK_DAMAGE,
                        PluginModifier.Operation.ADD, 1.0)),
                Map.of(),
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

    /**
     * Full registry view: guns + plugins + the given attribute_meta registry,
     * with the gun registered under {@link #GUN_ID}.
     */
    private static RegistryAccess access(Registry<AttributeMeta> metas, GunDefinition gun) {
        MappedRegistry<GunDefinition> guns = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        Registry.register(guns, GUN_ID, gun);
        MappedRegistry<PluginDefinition> plugins = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(plugins, PLUGIN_ID, pluginDef());
        return new RegistryAccess.ImmutableRegistryAccess(List.of(guns, plugins, metas));
    }

    private static ItemStack gunStack(GunData gunData) {
        ItemStack stack = new ItemStack(Items.STICK);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), gunData);
        return stack;
    }

    private static ItemAttributeModifiers currentModifiers(ItemStack stack) {
        return stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
    }

    /** Asserts the stack's modifier component has exactly {@code expected} entries. */
    private static void assertModifierCount(ItemStack stack, int expected) {
        assertEquals(expected, currentModifiers(stack).modifiers().size(),
                "stack " + stack + " must carry " + expected + " modifier(s)");
    }

    /** Sums the {@code ADD_VALUE} amounts in an {@link ItemAttributeModifiers}. */
    private static void assertValue(ItemAttributeModifiers modifiers, double expected, String message) {
        double total = modifiers.modifiers().stream()
                .mapToDouble(m -> m.modifier().amount())
                .sum();
        assertEquals(expected, total, message);
    }

    /**
     * A {@link MappedRegistry} that counts how many times {@code entrySet()} is
     * invoked, so the full-table scan of {@code attribute_meta} is observable
     * without mocking.
     *
     * @param <T> the registry value type
     */
    private static final class CountingRegistry<T> extends MappedRegistry<T> {
        private int entrySetCalls;

        CountingRegistry(ResourceKey<? extends Registry<T>> key, Lifecycle lifecycle) {
            super(key, lifecycle);
        }

        @Override
        public Set<Map.Entry<ResourceKey<T>, T>> entrySet() {
            entrySetCalls++;
            return super.entrySet();
        }

        int entrySetCalls() {
            return entrySetCalls;
        }
    }
}