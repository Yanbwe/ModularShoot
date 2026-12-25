package org.yanbwe.modularshoot.shooting;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

/**
 * {@link RightClickHandler} 事件守卫测试：真实构造 NeoForge 交互事件并在事件总线
 * 订阅 {@link GunRightClickEvent}，覆盖主手枪械触发、空手/非枪不触发、副手不触发、
 * 底层事件已取消时不触发，以及空点/方块交互同样触发。
 */
class RightClickHandlerTest {

    @BeforeAll
    static void startBus() {
        NeoForge.EVENT_BUS.start();
    }

    private TestRegistryAccess access;
    private Player player;
    private ItemStack gun;
    private final List<GunRightClickEvent> fired = new ArrayList<>();
    private final Consumer<GunRightClickEvent> listener = fired::add;

    @BeforeEach
    void setUp() {
        access = TestRegistryAccess.create();
        player = TestPlayer.create(access);
        gun = TestGun.create("right_click").stack();
        player.setItemInHand(InteractionHand.MAIN_HAND, gun);
        NeoForge.EVENT_BUS.addListener(GunRightClickEvent.class, listener);
    }

    @AfterEach
    void tearDown() {
        NeoForge.EVENT_BUS.unregister(listener);
    }

    @Test
    void rightClickItemWithMainHandGunFiresEventOnce() {
        RightClickHandler.onRightClickItem(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        assertEquals(1, fired.size());
        assertEquals(player, fired.getFirst().getPlayer());
        assertEquals(gun, fired.getFirst().getGun());
    }

    @Test
    void nonGunInMainHandDoesNotFire() {
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIRT));
        RightClickHandler.onRightClickItem(new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND));
        RightClickHandler.onRightClickEmpty(new PlayerInteractEvent.RightClickEmpty(player, InteractionHand.MAIN_HAND));
        RightClickHandler.onRightClickBlock(blockEvent(InteractionHand.MAIN_HAND));
        assertTrue(fired.isEmpty());
    }

    @Test
    void offHandClickIsIgnoredEvenWhenMainHandHoldsGun() {
        RightClickHandler.onRightClickItem(new PlayerInteractEvent.RightClickItem(player, InteractionHand.OFF_HAND));
        RightClickHandler.onRightClickBlock(blockEvent(InteractionHand.OFF_HAND));
        assertTrue(fired.isEmpty());
    }

    @Test
    void canceledUnderlyingItemAndBlockEventsAreRespected() {
        PlayerInteractEvent.RightClickItem item = new PlayerInteractEvent.RightClickItem(player, InteractionHand.MAIN_HAND);
        item.setCanceled(true);
        RightClickHandler.onRightClickItem(item);
        PlayerInteractEvent.RightClickBlock block = blockEvent(InteractionHand.MAIN_HAND);
        block.setCanceled(true);
        RightClickHandler.onRightClickBlock(block);
        assertTrue(fired.isEmpty());
    }

    @Test
    void rightClickEmptyWithMainHandGunFires() {
        RightClickHandler.onRightClickEmpty(new PlayerInteractEvent.RightClickEmpty(player, InteractionHand.MAIN_HAND));
        assertEquals(1, fired.size());
        assertEquals(gun, fired.getFirst().getGun());
    }

    @Test
    void rightClickBlockWithMainHandGunFiresWithoutCancelingUnderlyingEvent() {
        PlayerInteractEvent.RightClickBlock event = blockEvent(InteractionHand.MAIN_HAND);
        RightClickHandler.onRightClickBlock(event);
        assertEquals(1, fired.size());
        assertEquals(gun, fired.getFirst().getGun());
        assertTrue(!event.isCanceled(), "handler is notification-only");
    }

    private PlayerInteractEvent.RightClickBlock blockEvent(InteractionHand hand) {
        BlockHitResult hit = new BlockHitResult(new Vec3(0.5, 65.0, 0.5), Direction.UP, new BlockPos(0, 64, 0), false);
        return new PlayerInteractEvent.RightClickBlock(player, hand, new BlockPos(0, 64, 0), hit);
    }
}
