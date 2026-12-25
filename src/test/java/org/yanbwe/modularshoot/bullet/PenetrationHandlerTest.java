package org.yanbwe.modularshoot.bullet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

/**
 * {@link PenetrationHandler} 纯逻辑测试：使用真实 {@link BulletManager}
 * 验证实体/方块穿透次数的消耗、去重集合记录与耗尽后的移除，以及零/负穿透
 * 直接移除的边界。
 */
class PenetrationHandlerTest {

    private static final ResourceKey<Level> DIMENSION =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:penetration_dim"));
    private TestRegistryAccess access;
    private BulletManager manager;
    private int nextId = 1;
    private ResourceLocation entityPenetrationId;
    private ResourceLocation blockPenetrationId;

    @BeforeEach
    void setUp() {
        access = TestRegistryAccess.create();
        manager = new BulletManager(DIMENSION);
        // 属性持有者在 bootstrap 之后才能解析，故不在类初始化阶段读取。
        entityPenetrationId = ModularShootAttributes.ENTITY_PENETRATION.getKey().location();
        blockPenetrationId = ModularShootAttributes.BLOCK_PENETRATION.getKey().location();
    }

    private BulletRecord registeredBullet(int entityPenetration, int blockPenetration) {
        Map<ResourceLocation, Double> stats = new HashMap<>();
        stats.put(entityPenetrationId, (double) entityPenetration);
        stats.put(blockPenetrationId, (double) blockPenetration);
        BulletSnapshot snapshot = new BulletSnapshot(
                stats, new HashMap<>(), null, null, null, null, new HashMap<>());
        int id = nextId++;
        BulletRecord bullet = new BulletRecord(snapshot, null, Vec3.ZERO, new Vec3(1, 0, 0), id, ComposedBulletStyle.DEFAULT);
        assertTrue(manager.addBullet(bullet));
        return bullet;
    }

    @Test
    void entityPenetrationContinuesUntilChargesAreSpent() {
        Player first = TestPlayer.create(access);
        Player second = TestPlayer.create(access);
        BulletRecord bullet = registeredBullet(1, 0);

        assertFalse(PenetrationHandler.handleEntityHit(bullet, first, manager), "first hit is penetrated");
        assertEquals(1, bullet.getPenetratedEntities().size());
        assertTrue(bullet.getPenetratedEntities().contains(first.getUUID()));
        assertNotNull(manager.getBulletById(bullet.getBulletId()), "bullet keeps flying after penetration");

        assertTrue(PenetrationHandler.handleEntityHit(bullet, second, manager), "second hit exhausts the charge");
        assertNull(manager.getBulletById(bullet.getBulletId()), "bullet removed on exhausted penetration");
    }

    @Test
    void zeroEntityPenetrationRemovesImmediatelyWithoutDedupEntry() {
        Player target = TestPlayer.create(access);
        BulletRecord bullet = registeredBullet(0, 0);
        assertTrue(PenetrationHandler.handleEntityHit(bullet, target, manager));
        assertTrue(bullet.getPenetratedEntities().isEmpty());
        assertNull(manager.getBulletById(bullet.getBulletId()));
    }

    @Test
    void multipleEntityChargesAllowSeveralDistinctPenetrations() {
        BulletRecord bullet = registeredBullet(2, 0);
        assertFalse(PenetrationHandler.handleEntityHit(bullet, TestPlayer.create(access), manager));
        assertFalse(PenetrationHandler.handleEntityHit(bullet, TestPlayer.create(access), manager));
        assertEquals(2, bullet.getPenetratedEntities().size());
        assertNotNull(manager.getBulletById(bullet.getBulletId()));
        assertTrue(PenetrationHandler.handleEntityHit(bullet, TestPlayer.create(access), manager));
        assertNull(manager.getBulletById(bullet.getBulletId()));
    }

    @Test
    void blockPenetrationContinuesUntilChargesAreSpent() {
        BulletRecord bullet = registeredBullet(0, 1);
        BlockPos first = new BlockPos(1, 64, 0);
        BlockPos second = new BlockPos(2, 64, 0);

        assertFalse(PenetrationHandler.handleBlockHit(bullet, first, Direction.WEST, manager));
        assertEquals(1, bullet.getPenetratedBlocks().size());
        assertTrue(bullet.getPenetratedBlocks().contains(first));
        assertNotNull(manager.getBulletById(bullet.getBulletId()));

        assertTrue(PenetrationHandler.handleBlockHit(bullet, second, Direction.WEST, manager));
        assertNull(manager.getBulletById(bullet.getBulletId()));
    }

    @Test
    void zeroOrNegativeBlockPenetrationRemovesImmediately() {
        BulletRecord zero = registeredBullet(0, 0);
        assertTrue(PenetrationHandler.handleBlockHit(zero, new BlockPos(1, 64, 0), Direction.UP, manager));
        assertTrue(zero.getPenetratedBlocks().isEmpty());

        BulletRecord negative = registeredBullet(0, -3);
        assertTrue(PenetrationHandler.handleBlockHit(negative, new BlockPos(1, 64, 0), Direction.UP, manager));
        assertTrue(negative.getPenetratedBlocks().isEmpty());
    }

    @Test
    void blockDedupSetOnlyRecordsPenetratedPositions() {
        BulletRecord bullet = registeredBullet(0, 2);
        BlockPos a = new BlockPos(1, 64, 0);
        BlockPos b = new BlockPos(2, 64, 0);
        assertFalse(PenetrationHandler.handleBlockHit(bullet, a, Direction.WEST, manager));
        assertFalse(PenetrationHandler.handleBlockHit(bullet, b, Direction.WEST, manager));
        assertEquals(2, bullet.getPenetratedBlocks().size());
        assertTrue(bullet.getPenetratedBlocks().containsAll(java.util.List.of(a, b)));
        assertTrue(bullet.getPenetratedEntities().isEmpty(), "block hits never touch the entity dedup set");
    }
}
