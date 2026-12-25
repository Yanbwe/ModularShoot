package org.yanbwe.modularshoot.plugin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

/**
 * {@link PluginLockService} 无头逻辑测试：锁定/解锁写入组件并递增
 * {@code modifierVersion}，未知实例、非枪、已处于目标状态均无副作用，
 * 并验证带注册表的刷新重载仍保持锁定语义。
 */
class PluginLockServiceTest {

    private static final ResourceLocation PLUGIN_ID = ResourceLocation.parse("modularshoot:test_lock_plugin");
    private static final ResourceLocation TYPE_ID = ResourceLocation.parse("modularshoot:test_lock_type");

    private TestRegistryAccess access;
    private TestGun gun;
    private UUID instanceId;
    private ItemStack stack;

    @BeforeEach
    void setUp() {
        access = TestRegistryAccess.create();
        gun = TestGun.create("lock").register(access);
        instanceId = UUID.randomUUID();
        stack = gun.stack();
        PluginInstance instance = new PluginInstance(PLUGIN_ID, instanceId, TYPE_ID, false);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), new GunData(
                gun.id(), UUID.randomUUID(), List.of(instance), 0, new CompoundTag()));
    }

    private GunData data() {
        return stack.get(ModularShootDataComponents.GUN_DATA.get());
    }

    @SuppressWarnings("deprecation")
    @Test
    void lockThenUnlockUpdatesComponentAndBumpsModifierVersionEachTime() {
        assertFalse(PluginLockService.isPluginLocked(stack, instanceId));
        PluginLockService.setPluginLocked(stack, instanceId, true);
        assertTrue(PluginLockService.isPluginLocked(stack, instanceId));
        assertTrue(data().installedPlugins().getFirst().locked());
        assertEquals(1, data().modifierVersion());

        PluginLockService.setPluginLocked(stack, instanceId, false);
        assertFalse(PluginLockService.isPluginLocked(stack, instanceId));
        assertEquals(2, data().modifierVersion());
    }

    @SuppressWarnings("deprecation")
    @Test
    void alreadyInRequestedStateIsNoOp() {
        PluginLockService.setPluginLocked(stack, instanceId, true);
        PluginLockService.setPluginLocked(stack, instanceId, true);
        assertTrue(PluginLockService.isPluginLocked(stack, instanceId));
        assertEquals(1, data().modifierVersion(), "no spurious version bump for an unchanged lock state");
    }

    @SuppressWarnings("deprecation")
    @Test
    void unknownInstanceLeavesDataUntouched() {
        PluginLockService.setPluginLocked(stack, UUID.randomUUID(), true);
        assertFalse(data().installedPlugins().getFirst().locked());
        assertEquals(0, data().modifierVersion());
        assertFalse(PluginLockService.isPluginLocked(stack, UUID.randomUUID()));
    }

    @SuppressWarnings("deprecation")
    @Test
    void nonGunOrDataLessStackIsIgnored() {
        ItemStack dirt = new ItemStack(Items.DIRT);
        PluginLockService.setPluginLocked(dirt, instanceId, true);
        assertFalse(PluginLockService.isPluginLocked(dirt, instanceId));
        assertFalse(PluginLockService.isPluginLocked(new ItemStack(Items.STICK), instanceId));
    }

    @Test
    void registryAwareOverloadStillLocksAndUnlocks() {
        PluginLockService.setPluginLocked(stack, instanceId, true, access);
        assertTrue(PluginLockService.isPluginLocked(stack, instanceId));
        assertEquals(1, data().modifierVersion());
        PluginLockService.setPluginLocked(stack, instanceId, false, access);
        assertFalse(PluginLockService.isPluginLocked(stack, instanceId));
        assertEquals(2, data().modifierVersion());
    }
}
