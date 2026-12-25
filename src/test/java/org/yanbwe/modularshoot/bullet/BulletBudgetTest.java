package org.yanbwe.modularshoot.bullet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.trait.RemoveReason;
import org.yanbwe.modularshoot.trait.TraitCallbacks;
import org.yanbwe.modularshoot.trait.TraitHookType;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;
import org.yanbwe.modularshoot.trait.TraitHookRegistryTestSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WP-03: active-bullet budget accounting (per player / per dimension), owner
 * reclaim on logout, and the maximum-lifetime removal reason.
 *
 * <p>Headless: the manager is constructed directly with a test dimension key
 * and never touches a {@code Level}. The lifetime tests call the package-private
 * {@link BulletTickHandler#processBullet} with a {@code null} level because the
 * aging and max-lifetime branches return before any level access.</p>
 */
class BulletBudgetTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
        net.neoforged.neoforge.registries.GameData.unfreezeData();
    }

    private static final ResourceKey<Level> DIM_KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:budget_dim"));
    private static final ResourceLocation LIFETIME_TRAIT = ResourceLocation.parse("modularshoot:test_budget_lifetime");

    private BulletManager manager;

    @BeforeEach
    void setUp() {
        TraitHookRegistryTestSupport.clear();
        manager = new BulletManager(DIM_KEY);
    }

    private static BulletRecord owned(int id, UUID owner) {
        return new BulletRecord(
                new BulletSnapshot(new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>()),
                owner, new Vec3(0, 0, 0), new Vec3(1, 0, 0), id, ComposedBulletStyle.DEFAULT);
    }

    private static BulletRecord withTrait(int id, UUID owner) {
        HashMap<ResourceLocation, Boolean> traits = new HashMap<>();
        traits.put(LIFETIME_TRAIT, true);
        return new BulletRecord(
                new BulletSnapshot(new HashMap<>(), traits, null, null, null, null, new HashMap<>()),
                owner, new Vec3(0, 0, 0), new Vec3(1, 0, 0), id, ComposedBulletStyle.DEFAULT);
    }

    // ------------------------------------------------------------------
    // Per-player budget
    // ------------------------------------------------------------------

    @Test
    void perPlayerLimitRejectsAdditionalBullets() {
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        assertEquals(512, limit, "default per-player budget");
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        for (int i = 1; i <= limit; i++) {
            assertTrue(manager.addBullet(owned(i, owner)), "bullet " + i + " fits the per-player budget");
        }
        assertFalse(manager.addBullet(owned(limit + 1, owner)), "the bullet over the per-player limit is rejected");
        assertNull(manager.getBulletById(limit + 1), "a rejected bullet is not indexed");
        assertEquals(limit, manager.getActiveBulletCount(owner));
        assertEquals(limit, manager.getActiveBulletCount(), "rejected bullets never reach the dimension count");

        assertTrue(manager.addBullet(owned(limit + 2, other)),
                "another player has an independent budget and is not blocked");
        assertEquals(1, manager.getActiveBulletCount(other));
    }

    @Test
    void removingOrReclaimingBulletsFreesPlayerBudget() {
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        UUID owner = UUID.randomUUID();
        for (int i = 1; i <= limit; i++) {
            manager.addBullet(owned(i, owner));
        }
        assertFalse(manager.addBullet(owned(9001, owner)));

        manager.removeBullet(1, RemoveReason.MANUAL);
        assertEquals(limit - 1, manager.getActiveBulletCount(owner), "removal decrements the owner count");
        assertTrue(manager.addBullet(owned(9002, owner)), "the freed slot can be reused");
        assertFalse(manager.addBullet(owned(9003, owner)));

        int removed = manager.evictBulletsOwnedBy(owner);
        assertEquals(limit, removed, "evictBulletsOwnedBy removes every bullet of the owner");
        assertEquals(0, manager.getActiveBulletCount(owner));
        assertEquals(0, manager.getActiveBulletCount());
        assertFalse(manager.getOwnerCountsForTests().containsKey(owner), "the owner's budget entry is dropped");
        assertTrue(manager.addBullet(owned(9004, owner)), "a reconnecting player starts with a fresh budget");
    }

    @Test
    void ownerReclaimLeavesOtherPlayersBulletsAlone() {
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        for (int i = 1; i <= 5; i++) {
            manager.addBullet(owned(i, owner));
            manager.addBullet(owned(100 + i, other));
        }
        assertEquals(5, manager.evictBulletsOwnedBy(owner));
        assertEquals(0, manager.getActiveBulletCount(owner));
        assertEquals(5, manager.getActiveBulletCount(other), "another player's bullets survive the reclaim");
        assertEquals(5, manager.getActiveBulletCount());
    }

    @Test
    void ownerlessBulletsOnlyCountTowardsTheDimensionLimit() {
        int playerLimit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        int count = playerLimit + 50;
        for (int i = 1; i <= count; i++) {
            assertTrue(manager.addBullet(owned(i, null)), "ownerless bullet " + i + " is not limited per player");
        }
        assertEquals(count, manager.getActiveBulletCount());
        assertTrue(manager.getOwnerCountsForTests().isEmpty(), "ownerless bullets create no owner accounting");
    }

    // ------------------------------------------------------------------
    // Per-dimension budget
    // ------------------------------------------------------------------

    @Test
    void perDimensionLimitRejectsAdditionalBulletsAcrossOwners() {
        int dimensionLimit = ModularShootCommonConfig.getBulletLimitPerDimension();
        int playerLimit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        assertEquals(4096, dimensionLimit, "default per-dimension budget");
        List<UUID> owners = new ArrayList<>();
        int id = 0;
        for (int ownerIndex = 0; ownerIndex * playerLimit < dimensionLimit; ownerIndex++) {
            UUID owner = UUID.randomUUID();
            owners.add(owner);
            for (int i = 0; i < playerLimit && id < dimensionLimit; i++) {
                id++;
                assertTrue(manager.addBullet(owned(id, owner)), "bullet " + id + " fits the dimension budget");
            }
        }
        assertEquals(dimensionLimit, manager.getActiveBulletCount());

        UUID fresh = UUID.randomUUID();
        assertFalse(manager.addBullet(owned(dimensionLimit + 1, fresh)),
                "a fresh owner is still rejected when the dimension is full");
        assertNull(manager.getBulletById(dimensionLimit + 1));
        assertEquals(dimensionLimit, manager.getActiveBulletCount());

        // Removing a single bullet frees exactly one dimension slot.
        manager.removeBullet(1, RemoveReason.EXPIRED);
        assertTrue(manager.addBullet(owned(dimensionLimit + 2, fresh)), "the freed dimension slot can be reused");
        assertFalse(manager.addBullet(owned(dimensionLimit + 3, fresh)));
        assertEquals(dimensionLimit, manager.getActiveBulletCount());
    }

    @Test
    void evictAllClearsOwnerAccounting() {
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        for (int i = 1; i <= 4; i++) {
            manager.addBullet(owned(i, a));
            manager.addBullet(owned(100 + i, b));
        }
        manager.evictAll(RemoveReason.DIMENSION_UNLOAD);
        assertEquals(0, manager.getActiveBulletCount());
        assertEquals(0, manager.getActiveBulletCount(a));
        assertEquals(0, manager.getActiveBulletCount(b));
        assertTrue(manager.getOwnerCountsForTests().isEmpty(), "batch eviction releases all owner accounting");
    }

    // ------------------------------------------------------------------
    // Per-player budget is global across dimensions (WP-03 / R8 follow-up)
    // ------------------------------------------------------------------

    private static final ResourceKey<Level> OTHER_DIM_KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:budget_dim_other"));

    @Test
    void ownerBudgetIsSharedAcrossDimensions() {
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        UUID owner = UUID.randomUUID();
        BulletManager otherDim = new BulletManager(OTHER_DIM_KEY);
        int firstShare = limit / 2;
        for (int i = 1; i <= firstShare; i++) {
            assertTrue(manager.addBullet(owned(i, owner)), "bullet " + i + " fits the global per-player budget");
        }
        for (int i = 1; i <= limit - firstShare; i++) {
            assertTrue(otherDim.addBullet(owned(10_000 + i, owner)),
                    "bullet " + i + " in the other dimension fits the same global budget");
        }
        assertEquals(limit, manager.getActiveBulletCount(owner), "owner count is summed across dimensions");
        assertEquals(limit, otherDim.getActiveBulletCount(owner));
        assertFalse(otherDim.addBullet(owned(20_000, owner)),
                "a bullet in another dimension is rejected once the global per-player budget is full");
        assertFalse(manager.addBullet(owned(20_001, owner)), "the original dimension cannot add one more either");
        assertEquals(firstShare, manager.getActiveBulletCount(), "per-dimension totals stay separate");
        assertEquals(limit - firstShare, otherDim.getActiveBulletCount());

        manager.removeBullet(1, RemoveReason.EXPIRED);
        assertEquals(limit - 1, otherDim.getActiveBulletCount(owner), "removal in one dimension frees the global budget");
        assertTrue(otherDim.addBullet(owned(20_002, owner)),
                "a slot freed in dimension A is usable from dimension B");
        assertFalse(manager.addBullet(owned(20_003, owner)), "the global budget is full again");
    }

    @Test
    void logoutReclaimReleasesOwnerBudgetAcrossDimensions() {
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        UUID owner = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        BulletManager otherDim = new BulletManager(OTHER_DIM_KEY);
        for (int i = 1; i <= limit; i++) {
            boolean inOther = (i & 1) == 0;
            assertTrue((inOther ? otherDim : manager).addBullet(owned(inOther ? 100_000 + i : i, owner)),
                    "bullet " + i + " fits the global budget");
        }
        assertTrue(otherDim.addBullet(owned(200_000, other)), "another player has an independent budget");
        assertFalse(otherDim.addBullet(owned(200_001, owner)), "the global budget is full");

        int removed = BulletManager.evictBulletsOwnedByEverywhere(owner);
        assertEquals(limit, removed, "logout reclaim evicts the owner's bullets from every dimension");
        assertEquals(0, manager.getActiveBulletCount(owner));
        assertEquals(0, otherDim.getActiveBulletCount(owner));
        assertFalse(manager.getOwnerCountsForTests().containsKey(owner), "the owner's budget entry is dropped");
        assertFalse(otherDim.getOwnerCountsForTests().containsKey(owner), "the other dimension's entry is dropped too");
        assertEquals(1, otherDim.getActiveBulletCount(other), "another player's bullets survive the logout reclaim");
        assertTrue(manager.addBullet(owned(300_000, owner)), "the reconnecting player starts with a fresh budget");
        assertTrue(otherDim.addBullet(owned(300_001, owner)));
        manager.clearAll();
        otherDim.clearAll();
    }

    @Test
    void evictAllInOneDimensionReleasesOnlyThatDimensionsShare() {
        UUID owner = UUID.randomUUID();
        BulletManager otherDim = new BulletManager(OTHER_DIM_KEY);
        for (int i = 1; i <= 3; i++) {
            assertTrue(manager.addBullet(owned(i, owner)));
            assertTrue(otherDim.addBullet(owned(100 + i, owner)));
        }
        assertEquals(6, manager.getActiveBulletCount(owner), "both dimensions count towards the owner");
        manager.evictAll(RemoveReason.DIMENSION_UNLOAD);
        assertEquals(3, manager.getActiveBulletCount(owner), "the other dimension's bullets still count");
        assertEquals(3, otherDim.getActiveBulletCount(owner));
        otherDim.clearAll();
        assertEquals(0, otherDim.getActiveBulletCount(owner), "clearAll releases the remaining share");
        assertEquals(0, manager.getActiveBulletCount(owner));
    }

    // ------------------------------------------------------------------
    // Factory / coordinator null handling on budget rejection
    // ------------------------------------------------------------------

    @Test
    void factoryReturnsNullAndConsumesNoIdSlotWhenBudgetIsFull() {
        int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
        UUID owner = UUID.randomUUID();
        for (int i = 1; i <= limit; i++) {
            manager.addBullet(owned(i, owner));
        }
        int firstId = manager.nextBulletId();
        BulletFactory factory = new BulletFactory((ra, snapshot, gunData) -> ComposedBulletStyle.DEFAULT);
        BulletSnapshot snapshot = new BulletSnapshot(new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>());
        BulletRecord created = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, Vec3.ZERO, new Vec3(1, 0, 0), snapshot, owner, null);
        assertNull(created, "the factory reports a budget rejection as null");
        assertEquals(limit, manager.getActiveBulletCount(), "no bullet was registered");
        assertEquals(limit, manager.getActiveBulletCount(owner), "no owner count leaked for the rejected bullet");
        assertEquals(firstId + 2, manager.nextBulletId(),
                "the rejected attempt consumed exactly one id (ids are never reused)");
    }

    @Test
    void coordinatorDoesNotMarkBeforeBudgetCheck() throws Exception {
        String source = read("src/main/java/org/yanbwe/modularshoot/bullet/CreationCoordinator.java");
        int nullCheck = source.indexOf("if (bullet == null)");
        int mark = source.indexOf("marker.mark(level, bullet)");
        assertTrue(nullCheck >= 0, "fireBullet has the budget-rejection branch");
        assertTrue(mark > nullCheck, "marker.mark only runs after the null (budget rejected) check");
        assertTrue(source.indexOf("return null;", nullCheck) < mark, "the rejection branch returns before marking");
    }

    // ------------------------------------------------------------------
    // Maximum lifetime
    // ------------------------------------------------------------------

    @Test
    void bulletBeyondMaxLifetimeExpiresWithMaxLifetimeReason() {
        int maxLifetime = ModularShootCommonConfig.getBulletMaxLifetimeTicks();
        assertEquals(1200, maxLifetime, "default max lifetime");
        AtomicInteger expires = new AtomicInteger();
        AtomicReference<RemoveReason> removedWith = new AtomicReference<>();
        TraitHookRegistry.register(LIFETIME_TRAIT, TraitHookType.ON_EXPIRE,
                (TraitCallbacks.TraitExpireCallback) (bullet, snapshot) -> expires.incrementAndGet());
        TraitHookRegistry.register(LIFETIME_TRAIT, TraitHookType.ON_REMOVE,
                (TraitCallbacks.TraitRemoveCallback) (bullet, snapshot, reason) -> removedWith.set(reason));

        UUID owner = UUID.randomUUID();
        BulletRecord bullet = withTrait(1, owner);
        for (int i = 0; i < maxLifetime; i++) {
            bullet.incrementAge();
        }
        assertEquals(maxLifetime, bullet.getAge());
        assertTrue(manager.addBullet(bullet));

        BulletTickHandler.processBullet(null, manager, bullet, new HashMap<>());

        assertNull(manager.getBulletById(1), "the bullet is removed from the manager");
        assertEquals(1, expires.get(), "ON_EXPIRE fires once before removal");
        assertEquals(RemoveReason.MAX_LIFETIME, removedWith.get(), "removal reason is MAX_LIFETIME, not EXPIRED");
        assertEquals(0, manager.getActiveBulletCount(owner), "the owner budget is released on lifetime expiry");
        assertEquals(0, manager.getActiveBulletCount());
    }

    @Test
    void bulletAtExactlyMaxAgeIsNotYetRemovedForLifetime() {
        int maxLifetime = ModularShootCommonConfig.getBulletMaxLifetimeTicks();
        AtomicReference<RemoveReason> removedWith = new AtomicReference<>();
        TraitHookRegistry.register(LIFETIME_TRAIT, TraitHookType.ON_REMOVE,
                (TraitCallbacks.TraitRemoveCallback) (bullet, snapshot, reason) -> removedWith.set(reason));

        // A stationary snapshot (no speed stat) is removed by the stationary
        // branch once the max-lifetime branch lets it through, which proves
        // the boundary is strictly "age > maxLifetime".
        BulletRecord bullet = withTrait(1, UUID.randomUUID());
        for (int i = 0; i < maxLifetime - 1; i++) {
            bullet.incrementAge();
        }
        assertTrue(manager.addBullet(bullet));
        BulletTickHandler.processBullet(null, manager, bullet, new HashMap<>());

        assertEquals(maxLifetime, bullet.getAge(), "this tick only reached exactly the maximum age");
        assertNull(manager.getBulletById(1));
        assertEquals(RemoveReason.EXPIRED, removedWith.get(),
                "at exactly maxLifetime the bullet is not yet removed for lifetime; the stationary branch wins");
    }

    @Test
    void removedBulletFiresHooksOnlyOnceEvenIfProcessedAgain() {
        int maxLifetime = ModularShootCommonConfig.getBulletMaxLifetimeTicks();
        AtomicInteger removes = new AtomicInteger();
        TraitHookRegistry.register(LIFETIME_TRAIT, TraitHookType.ON_REMOVE,
                (TraitCallbacks.TraitRemoveCallback) (bullet, snapshot, reason) -> removes.incrementAndGet());
        BulletRecord bullet = withTrait(1, UUID.randomUUID());
        for (int i = 0; i < maxLifetime; i++) {
            bullet.incrementAge();
        }
        assertTrue(manager.addBullet(bullet));
        BulletTickHandler.processBullet(null, manager, bullet, new HashMap<>());
        BulletTickHandler.processBullet(null, manager, bullet, new HashMap<>());
        assertEquals(1, removes.get(), "a stale record processed again after removal does not fire hooks twice");
    }

    @Test
    void maxLifetimeConfigGettersFallBackToDefaultsWithoutASpec() {
        assertFalse(ModularShootCommonConfig.SPEC.isLoaded(), "headless tests run without a loaded config spec");
        assertEquals(4096, ModularShootCommonConfig.getBulletLimitPerDimension());
        assertEquals(512, ModularShootCommonConfig.getBulletLimitPerPlayer());
        assertEquals(1200, ModularShootCommonConfig.getBulletMaxLifetimeTicks());
        assertEquals(2, ModularShootCommonConfig.getActionMinIntervalTicks());
    }

    private static String read(String relative) throws Exception {
        Path dir = Path.of("").toAbsolutePath();
        for (int i = 0; i < 8 && dir != null; i++) {
            Path candidate = dir.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                return Files.readString(candidate, StandardCharsets.UTF_8);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("cannot locate " + relative);
    }
}
