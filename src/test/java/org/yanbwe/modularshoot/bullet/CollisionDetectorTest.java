package org.yanbwe.modularshoot.bullet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.support.TestCollisionLevel;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

/**
 * {@link CollisionDetector} 纯逻辑测试：通过可编程关卡桩覆盖最近命中、
 * 同距时方块优先、射手/已穿透/死亡实体过滤、子弹半径膨胀、已穿透方块跳过
 * 与每刻每区块候选缓存复用。不依赖服务端或 GameTest 运行器。
 */
class CollisionDetectorTest {

    private static final Vec3 PREV = new Vec3(0.5, 64.5, 0.5);
    private static final Vec3 CUR = new Vec3(8.5, 64.5, 0.5);
    private static final BlockPos BLOCK_FAR = new BlockPos(5, 64, 0);
    private static final BlockPos BLOCK_NEAR = new BlockPos(1, 64, 0);

    private TestRegistryAccess access;
    private TestCollisionLevel level;
    private ResourceLocation bulletSizeId;

    @BeforeEach
    void setUp() {
        access = TestRegistryAccess.create();
        level = new TestCollisionLevel(access);
        // 属性持有者在 bootstrap 之后才能解析，故不在类初始化阶段读取。
        bulletSizeId = ModularShootAttributes.BULLET_SIZE.getKey().location();
    }

    private BulletRecord bullet(UUID shooter, double bulletSize, Vec3 position) {
        Map<ResourceLocation, Double> stats = new HashMap<>();
        stats.put(bulletSizeId, bulletSize);
        BulletSnapshot snapshot = new BulletSnapshot(
                stats, new HashMap<>(), null, null, null, null, new HashMap<>());
        return new BulletRecord(snapshot, shooter, position, new Vec3(1, 0, 0), 1, ComposedBulletStyle.DEFAULT);
    }

    private BulletRecord bullet(UUID shooter, double bulletSize) {
        return bullet(shooter, bulletSize, PREV);
    }

    private Player targetAt(double minX, double minY) {
        Player target = TestPlayer.create(access);
        target.setPos(minX + 0.3, minY, 0.5);
        target.setBoundingBox(new AABB(minX, minY, 0.2, minX + 0.6, minY + 1.8, 0.8));
        return target;
    }

    @Test
    void noBlockAndNoEntityYieldsNone() {
        CollisionResult result = CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.NONE, result.hitType());
        assertEquals(Double.MAX_VALUE, result.distance());
        assertNull(result.hitEntity());
        assertNull(result.blockPos());
        assertEquals(1, level.clipCalls(), "one centre-line clip for an empty penetrated set");
    }

    @Test
    void blockOnlyHitReportsPositionFaceAndDistance() {
        level.enqueueClipResults(TestCollisionLevel.blockHit(5.0, 64.5, 0.5, BLOCK_FAR, Direction.WEST));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.BLOCK, result.hitType());
        assertEquals(BLOCK_FAR, result.blockPos());
        assertEquals(Direction.WEST, result.blockFace());
        assertEquals(4.5, result.distance(), 1e-9);
    }

    @Test
    void nearerEntityWinsOverBlock() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        level.enqueueClipResults(TestCollisionLevel.blockHit(5.0, 64.5, 0.5, BLOCK_FAR, Direction.WEST));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.ENTITY, result.hitType());
        assertSame(target, result.hitEntity());
        assertEquals(2.5, result.distance(), 1e-9);
    }

    @Test
    void entityWinsOnlyWhenStrictlyCloserThanBlock() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        // Entity surface at x=3.0; place the block hit at the same distance.
        level.enqueueClipResults(TestCollisionLevel.blockHit(3.0, 64.5, 0.5, new BlockPos(3, 64, 0), Direction.WEST));
        CollisionResult tie = CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.BLOCK, tie.hitType(), "equal distance favours the block");
        assertEquals(2.5, tie.distance(), 1e-9);
    }

    @Test
    void closerBlockWinsOverEntity() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        level.enqueueClipResults(TestCollisionLevel.blockHit(1.7, 64.5, 0.5, BLOCK_NEAR, Direction.WEST));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.BLOCK, result.hitType());
        assertEquals(BLOCK_NEAR, result.blockPos());
        assertEquals(1.2, result.distance(), 1e-9);
    }

    @Test
    void shooterEntityIsSkipped() {
        Player shooter = targetAt(3.0, 64.0);
        level.setCandidates(List.of(shooter));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet(shooter.getUUID(), 0), PREV, CUR);
        assertEquals(CollisionResult.HitType.NONE, result.hitType());
    }

    @Test
    void alreadyPenetratedEntityIsSkipped() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        BulletRecord bullet = bullet(null, 0);
        bullet.addPenetratedEntity(target.getUUID());
        assertEquals(CollisionResult.HitType.NONE, CollisionDetector.detectCollision(level, bullet, PREV, CUR).hitType());
    }

    @Test
    void deadEntityIsSkipped() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        target.setRemoved(RemovalReason.KILLED);
        assertFalse(target.isAlive());
        assertEquals(CollisionResult.HitType.NONE, CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR).hitType());
    }

    @Test
    void positiveBulletRadiusInflatesEntityHitbox() {
        // The ray at y=64.5 passes 1.5 blocks below the uninflated hitbox.
        Player target = targetAt(3.0, 66.0);
        level.setCandidates(List.of(target));
        assertEquals(CollisionResult.HitType.NONE,
                CollisionDetector.detectCollision(level, bullet(null, 0), PREV, CUR).hitType());
        CollisionResult inflated = CollisionDetector.detectCollision(level, bullet(null, 2.0), PREV, CUR);
        assertEquals(CollisionResult.HitType.ENTITY, inflated.hitType());
        assertSame(target, inflated.hitEntity());
        assertEquals(0.5, inflated.distance(), 1e-9, "inflated surface reaches x=1.0, 0.5 blocks from the start");
    }

    @Test
    void penetratedBlockIsSkippedAndRayResumesJustPastHit() {
        BulletRecord bullet = bullet(null, 0);
        BlockPos penetrated = new BlockPos(1, 64, 0);
        BlockPos next = new BlockPos(4, 64, 0);
        bullet.addPenetratedBlock(penetrated);
        level.enqueueClipResults(
                TestCollisionLevel.blockHit(1.0, 64.5, 0.5, penetrated, Direction.WEST),
                TestCollisionLevel.blockHit(4.0, 64.5, 0.5, next, Direction.WEST));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet, PREV, CUR);
        assertEquals(CollisionResult.HitType.BLOCK, result.hitType());
        assertEquals(next, result.blockPos());
        assertEquals(3.5, result.distance(), 1e-9);
        assertEquals(2, level.clipCalls());
        Vec3 resumedFrom = level.clipContexts().get(1).getFrom();
        assertEquals(1.0 + 1e-4, resumedFrom.x, 1e-9, "second clip starts SKIP_NUDGE past the penetrated hit");
        assertEquals(64.5, resumedFrom.y, 1e-9);
        assertEquals(0.5, resumedFrom.z, 1e-9);
    }

    @Test
    void penetratedBlockSkipLoopIsBounded() {
        BulletRecord bullet = bullet(null, 0);
        BlockPos penetrated = new BlockPos(1, 64, 0);
        bullet.addPenetratedBlock(penetrated);
        BlockHitResult hit = TestCollisionLevel.blockHit(1.0, 64.5, 0.5, penetrated, Direction.WEST);
        level.enqueueClipResults(Collections.nCopies(64, hit).toArray(BlockHitResult[]::new));
        CollisionResult result = CollisionDetector.detectCollision(level, bullet, PREV, CUR);
        assertEquals(CollisionResult.HitType.NONE, result.hitType());
        assertEquals(64, level.clipCalls(), "skip loop stops at MAX_BLOCK_SKIPS");
    }

    @Test
    void entityCandidatesAreReusedWithinTickForContainedSearchBox() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        Map<Long, CollisionDetector.ChunkEntityQuery> cache = new HashMap<>();
        BulletRecord first = bullet(null, 0);
        BulletRecord second = bullet(null, 0, PREV);
        assertEquals(CollisionResult.HitType.ENTITY,
                CollisionDetector.detectCollision(level, first, PREV, CUR, cache).hitType());
        assertEquals(1, level.entityQueryCalls());
        assertTrue(cache.containsKey(0L), "cache keyed by chunk coordinates (0,0)");
        assertEquals(CollisionResult.HitType.ENTITY,
                CollisionDetector.detectCollision(level, second, PREV, CUR, cache).hitType());
        assertEquals(1, level.entityQueryCalls(), "second bullet reuses the cached chunk candidates");
        assertEquals(1, cache.size());
    }

    @Test
    void stepLeavingCachedChunkBoxQueriesUnionAndThenReusesWidenedBox() {
        Player target = targetAt(3.0, 64.0);
        level.setCandidates(List.of(target));
        Map<Long, CollisionDetector.ChunkEntityQuery> cache = new HashMap<>();
        Vec3 position = new Vec3(16.0, 64.5, 0.5);
        Vec3 prev = new Vec3(15.5, 64.5, 0.5);
        Vec3 cur = new Vec3(16.5, 64.5, 0.5);
        BulletRecord bullet = bullet(null, 0, position);
        CollisionDetector.detectCollision(level, bullet, prev, cur, cache);
        assertEquals(1, level.entityQueryCalls(), "first bullet misses the cache and widens the query box");
        CollisionDetector.ChunkEntityQuery widened = cache.values().iterator().next();
        assertTrue(widened.box().minX < 14.0, "widened box extends past the chunk column's own pad (minX 14.0) to cover the step");
        CollisionDetector.detectCollision(level, bullet, prev, cur, cache);
        assertEquals(1, level.entityQueryCalls(), "the widened cached box now contains the search box");
    }

    @Test
    void differentChunkDoesNotReuseCandidateCache() {
        level.setCandidates(List.of());
        Map<Long, CollisionDetector.ChunkEntityQuery> cache = new HashMap<>();
        CollisionDetector.detectCollision(level, bullet(null, 0, PREV), PREV, CUR, cache);
        Vec3 otherPos = new Vec3(32.5, 64.5, 0.5);
        CollisionDetector.detectCollision(level, bullet(null, 0, otherPos), otherPos, otherPos.add(8, 0, 0), cache);
        assertEquals(2, level.entityQueryCalls());
        assertEquals(2, cache.size());
    }
}
