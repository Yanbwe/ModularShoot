package org.yanbwe.modularshoot.api;

import java.util.HashMap;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.bullet.BulletManager;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WP-03: the public {@code fireBullet} facade reports an exhausted active-bullet
 * budget as {@link ApiErrorCode#WOULD_OVERFLOW} with the localised
 * {@code modularshoot.api.error.bullet_limit} message, and never registers a
 * bullet in that case.
 */
class ApiFacadeBulletLimitTest {

    private static final String LIMIT_KEY = "modularshoot.api.error.bullet_limit";

    private static BulletRecord filler(UUID owner, int id) {
        return new BulletRecord(
                new org.yanbwe.modularshoot.bullet.BulletSnapshot(new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>()),
                owner, Vec3.ZERO, new Vec3(1, 0, 0), id, ComposedBulletStyle.DEFAULT);
    }

    private static BulletSnapshot snapshot() {
        return ModularShootAPI.createBulletSnapshot()
                .damageType(Holder.direct(new DamageType("contract_explicit", DamageScaling.NEVER, 0.0F)))
                .build();
    }

    private static void assertLimitFailure(ApiResult<?> result) {
        assertTrue(result.isFailure(), () -> "expected a failure but was " + result);
        assertEquals(ApiErrorCode.WOULD_OVERFLOW, result.errorCode());
        Component message = result.messageOrNull();
        assertNotNull(message, "the overflow failure carries a player-facing message");
        assertTrue(message.getContents() instanceof TranslatableContents, "message is a translation key");
        assertEquals(LIMIT_KEY, ((TranslatableContents) message.getContents()).getKey());
        assertEquals(Component.translatable(LIMIT_KEY), message);
    }

    @Test
    void perPlayerBudgetOverflowIsReportedAsWouldOverflow() {
        RegistryAccess access = TestRegistryAccess.create();
        Player player = TestPlayer.create(access);
        Level level = player.level();
        BulletManager manager = BulletManager.get(level);
        UUID shooter = UUID.randomUUID();
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        for (int i = 0; i < limit; i++) {
            assertTrue(manager.addBullet(filler(shooter, manager.nextBulletId())), "filler " + i);
        }
        assertEquals(limit, manager.getActiveBulletCount(shooter));

        ApiResult<BulletHandle> rejected = ModularShootAPI.fireBullet(
                level, new Vec3(0, 0, 0), new Vec3(1, 0, 0), snapshot(), shooter);
        assertLimitFailure(rejected);
        assertEquals(limit, manager.getActiveBulletCount(), "no bullet was registered on the overflow path");
        assertEquals(limit, manager.getActiveBulletCount(shooter));

        manager.evictBulletsOwnedBy(shooter);
        ApiResult<BulletHandle> accepted = ModularShootAPI.fireBullet(
                level, new Vec3(0, 0, 0), new Vec3(1, 0, 0), snapshot(), shooter);
        assertTrue(accepted.isSuccess(), () -> "after the budget was reclaimed the shot succeeds: " + accepted);
        assertNotNull(accepted.orElseThrow());
        manager.clearAll();
    }

    @Test
    void dimensionBudgetOverflowIsReportedAsWouldOverflow() {
        RegistryAccess access = TestRegistryAccess.create();
        Player player = TestPlayer.create(access);
        Level level = player.level();
        BulletManager manager = BulletManager.get(level);
        int dimensionLimit = ModularShootCommonConfig.getBulletLimitPerDimension();
        for (int i = 0; i < dimensionLimit; i++) {
            assertTrue(manager.addBullet(filler(null, manager.nextBulletId())), "filler " + i);
        }
        assertEquals(dimensionLimit, manager.getActiveBulletCount());

        ApiResult<BulletHandle> rejected = ModularShootAPI.fireBullet(
                level, new Vec3(0, 0, 0), new Vec3(1, 0, 0), snapshot(), UUID.randomUUID());
        assertLimitFailure(rejected);
        assertEquals(dimensionLimit, manager.getActiveBulletCount());
        assertNull(rejected.valueOrNull());
        manager.clearAll();
    }
}
