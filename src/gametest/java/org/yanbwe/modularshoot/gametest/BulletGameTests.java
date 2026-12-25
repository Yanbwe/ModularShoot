package org.yanbwe.modularshoot.gametest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.bullet.BulletManager;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.trait.RemoveReason;

/**
 * WP-03 runtime smoke tests for the per-dimension {@link BulletManager}: the
 * coarse-grid range query returns a deterministic id order and the per-player
 * budget rejects bullets over the limit and frees the slots on eviction.
 *
 * <p>All bullets are registered directly through {@code addBullet} with a
 * random owner (or no owner) at far-away coordinates, and are removed again
 * before the test method returns, so no bullet ever reaches a server tick or
 * another test.</p>
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class BulletGameTests {

    private static BulletRecord record(int id, Vec3 position, UUID shooter) {
        return new BulletRecord(
                new BulletSnapshot(Map.of(), Map.of(), null, null, null, null, Map.of()),
                shooter, position, new Vec3(1.0, 0.0, 0.0), id, ComposedBulletStyle.DEFAULT);
    }

    @GameTest(template = "empty")
    public void spatialQueryIsStablyOrderedById(GameTestHelper helper) {
        BulletManager manager = BulletManager.get(helper.getLevel());
        Vec3 center = new Vec3(30000.0, 100.0, 30000.0);
        int first = manager.nextBulletId();
        int second = manager.nextBulletId();
        int third = manager.nextBulletId();
        int outside = manager.nextBulletId();
        List<Integer> added = new ArrayList<>();
        try {
            // Insert out of id order to prove the query sorts the result itself.
            helper.assertTrue(manager.addBullet(record(third, center.add(0.0, 0.0, -3.0), null)), "add third");
            added.add(third);
            helper.assertTrue(manager.addBullet(record(first, center.add(1.0, 0.0, 0.0), null)), "add first");
            added.add(first);
            helper.assertTrue(manager.addBullet(record(second, center.add(-2.0, 0.0, 1.0), null)), "add second");
            added.add(second);
            helper.assertTrue(manager.addBullet(record(outside, center.add(50.0, 0.0, 0.0), null)), "add outside");
            added.add(outside);

            List<BulletRecord> hits = manager.getActiveBulletsInRange(center, 8.0);
            List<Integer> ids = new ArrayList<>();
            for (BulletRecord hit : hits) {
                ids.add(hit.getBulletId());
            }
            helper.assertTrue(ids.contains(first) && ids.contains(second) && ids.contains(third),
                    "all three in-range bullets are returned: " + ids);
            helper.assertTrue(!ids.contains(outside), "the out-of-range bullet is excluded: " + ids);
            for (int i = 1; i < ids.size(); i++) {
                helper.assertTrue(ids.get(i - 1) < ids.get(i), "results are ordered by ascending bullet id: " + ids);
            }
            helper.assertTrue(manager.getActiveBulletsInRange(center, 0.0).isEmpty(),
                    "a zero radius only matches bullets exactly at the center");
            helper.assertTrue(manager.getActiveBulletsInRange(center, Double.NaN).isEmpty(),
                    "a NaN radius returns no bullets");
            helper.assertTrue(manager.getActiveBulletsInRange(center, -1.0).isEmpty(),
                    "a negative radius returns no bullets");
        } finally {
            for (int id : added) {
                manager.removeBullet(id, RemoveReason.EXPIRED);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void perPlayerBudgetRejectsOverLimitAndEvictionFreesIt(GameTestHelper helper) {
        BulletManager manager = BulletManager.get(helper.getLevel());
        UUID owner = UUID.randomUUID();
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        helper.assertTrue(limit > 0 && limit <= 4096, "the loaded per-player limit must be sane, got " + limit);
        List<Integer> added = new ArrayList<>();
        try {
            for (int i = 0; i < limit; i++) {
                int id = manager.nextBulletId();
                boolean accepted = manager.addBullet(record(id, new Vec3(31000.0 + i * 0.01, 100.0, 31000.0), owner));
                if (!accepted) {
                    helper.assertTrue(false, "add #" + i + " was rejected before the limit (" + limit + ") was reached");
                }
                added.add(id);
            }
            helper.assertTrue(manager.getActiveBulletCount(owner) == limit,
                    "all " + limit + " bullets count against the owner, got " + manager.getActiveBulletCount(owner));
            int rejectedId = manager.nextBulletId();
            boolean acceptedOverLimit = manager.addBullet(record(rejectedId, new Vec3(31000.0, 100.0, 31000.0), owner));
            helper.assertTrue(!acceptedOverLimit, "the bullet over the per-player limit is rejected");
            helper.assertTrue(manager.getActiveBulletCount(owner) == limit, "a rejected bullet is not counted");
            helper.assertTrue(manager.getBulletById(rejectedId) == null, "a rejected bullet is not registered");

            int evicted = manager.evictBulletsOwnedBy(owner);
            added.clear();
            helper.assertTrue(evicted == limit, "evicting the owner removes all of their bullets, got " + evicted);
            helper.assertTrue(manager.getActiveBulletCount(owner) == 0, "owner accounting is cleared after eviction");

            int afterEvict = manager.nextBulletId();
            boolean acceptedAfterEvict = manager.addBullet(record(afterEvict, new Vec3(31000.0, 100.0, 31000.0), owner));
            helper.assertTrue(acceptedAfterEvict, "a slot is free again after eviction");
            if (acceptedAfterEvict) {
                added.add(afterEvict);
            }
        } finally {
            manager.evictBulletsOwnedBy(owner);
        }
        helper.assertTrue(manager.getActiveBulletCount(owner) == 0, "cleanup evicted every bullet of the test owner");
        helper.succeed();
    }
}
