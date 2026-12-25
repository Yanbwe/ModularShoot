package org.yanbwe.modularshoot.bullet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.trait.TraitHookRegistryTestSupport;
import org.yanbwe.modularshoot.trait.TraitHookRegistry;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Headless unit tests for 阶段 6 / 任务 6.3 — BulletManager 职责拆分.
 *
 * <p>Verifies two architectural guarantees after the split:</p>
 * <ul>
 *   <li>{@link BulletFactory} owns bullet <em>creation</em>: it composes the
 *       visual style at creation, allocates a fresh per-dimension id from the
 *       manager, and registers the produced record. It performs no network
 *       marking (that is the caller / {@code CreationCoordinator}'s job).</li>
 *   <li>{@link BulletManager} is storage/retrieval only — it no longer exposes
 *       the old mixed {@code fireBullet} entry point that performed visual
 *       composition and network marking in-line.</li>
 * </ul>
 *
 * <p>Like {@link BulletSpatialIndexTest}, this is fully headless: {@link BulletRecord}
 * is constructed from a plain {@link BulletSnapshot}, {@link Vec3} and a stubbed
 * composer, and the spatial index needs no {@code Level}. The {@link BulletFactory}
 * constructor is package-private and accepts an injectable {@code Composer} so the
 * test can stub composition without a running registry.</p>
 */
class BulletFactoryTest {

    // ---- Environment bootstrap (same recipe as BulletSpatialIndexTest) ----

    static {
        // FML shim: FeatureFlags.<clinit> -> FeatureFlagLoader needs a
        // non-null LoadingModList; of() installs an empty instance.
        net.neoforged.fml.loading.LoadingModList.of(
                List.of(), List.of(), List.of(), List.of(), Map.of());
        // DataFixers.<clinit> requires a current game version.
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        // Full vanilla registry bootstrap (also freezes vanilla registries via
        // the NeoForge vanillaSnapshot patch).
        net.minecraft.server.Bootstrap.bootStrap();
        // Reopen the registries for test-side registration.
        net.neoforged.neoforge.registries.GameData.unfreezeData();
    }

    private static final ResourceKey<Level> DIM_KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:dim"));

    /** A fixed composed style the stubbed composer always returns. */
    private static final ComposedBulletStyle TEST_STYLE = ComposedBulletStyle.DEFAULT;

    private BulletManager manager;

    @BeforeEach
    void setUp() {
        TraitHookRegistryTestSupport.clear();
        manager = new BulletManager(DIM_KEY);
    }

    private static BulletSnapshot emptySnapshot() {
        return new BulletSnapshot(
                new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>());
    }

    /**
     * Builds a factory whose composer is stubbed to always return
     * {@link #TEST_STYLE}, so creation never touches the real registry.
     */
    private static BulletFactory stubbedFactory() {
        return new BulletFactory((ra, snapshot, gunData) -> TEST_STYLE);
    }

    // ------------------------------------------------------------------
    // BulletFactory composes + registers (creation logic correct)
    // ------------------------------------------------------------------

    @Test
    void factoryFreezesComposedStyleAtCreation() {
        BulletFactory factory = stubbedFactory();
        BulletSnapshot snapshot = emptySnapshot();
        Vec3 pos = new Vec3(1, 0, 1);
        // Non-normalized direction is supplied to verify the record normalises it.
        Vec3 direction = new Vec3(2, 0, 0);

        BulletRecord bullet = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, pos, direction, snapshot, null, null);

        assertSame(TEST_STYLE, bullet.getComposedStyle(),
                "factory must freeze the composer's visual style at creation");
        assertNotSame(snapshot, bullet.getSnapshot(),
                "factory must expose its own snapshot copy, not the caller's mutable instance");
        assertEquals(new Vec3(1, 0, 0), bullet.getDirection(),
                "factory-created bullet must normalise the supplied direction");
    }

    @Test
    void factoryRegistersProducedBulletInManager() {
        BulletFactory factory = stubbedFactory();
        BulletSnapshot snapshot = emptySnapshot();
        Vec3 pos = new Vec3(0, 0, 0);

        BulletRecord bullet = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, pos, new Vec3(1, 0, 0), snapshot, null, null);

        assertSame(bullet, manager.getBulletById(bullet.getBulletId()),
                "factory must register the produced bullet so the manager can retrieve it");
        assertTrue(manager.getActiveBulletsInRange(pos, 50.0).contains(bullet),
                "the registered bullet must be in the manager's spatial index");
    }

    @Test
    void factoryAllocatesFreshIdPerCreation() {
        BulletFactory factory = stubbedFactory();
        BulletSnapshot snapshot = emptySnapshot();
        Vec3 pos = new Vec3(0, 0, 0);

        BulletRecord first = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, pos, new Vec3(1, 0, 0), snapshot, null, null);
        BulletRecord second = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, pos, new Vec3(1, 0, 0), snapshot, null, null);

        assertNotEquals(first.getBulletId(), second.getBulletId(),
                "each bullet must get a fresh unique per-dimension id");
        assertNotNull(manager.getBulletById(first.getBulletId()));
        assertNotNull(manager.getBulletById(second.getBulletId()));
    }

    // ------------------------------------------------------------------
    // BulletManager is storage/retrieval only
    // ------------------------------------------------------------------

    @Test
    void bulletManagerNoLongerExposesMixedFireBullet() {
        // The old BulletManager.fireBullet(Level, Vec3, Vec3, BulletSnapshot, UUID)
        // in-line visual composition and network marking. After the split the
        // manager must be storage-only: invoking creation must route through
        // BulletFactory, so a matching public fireBullet method must not exist.
        assertThrows(NoSuchMethodException.class,
                () -> BulletManager.class.getMethod(
                        "fireBullet",
                        Level.class, Vec3.class, Vec3.class, BulletSnapshot.class, UUID.class),
                "BulletManager must not expose the mixed fireBullet creation entry point");
    }

    // ------------------------------------------------------------------
    // Snapshot ownership: defensive copy + read-only handle view
    // ------------------------------------------------------------------

    private static final ResourceLocation STAT_ID = ResourceLocation.parse("modularshoot:test_stat");
    private static final ResourceLocation TRAIT_ID = ResourceLocation.parse("modularshoot:test_trait");
    private static final ResourceLocation STATE_ID = ResourceLocation.parse("modularshoot:test_state");

    private static Holder<DamageType> damageHolder(String id) {
        return Holder.direct(new DamageType(id, DamageScaling.NEVER, 0.0f));
    }

    private static BulletSnapshot populatedSnapshot(Holder<DamageType> damageType) {
        Map<ResourceLocation, Double> stats = new HashMap<>();
        stats.put(STAT_ID, 1.5);
        Map<ResourceLocation, Boolean> traits = new HashMap<>();
        traits.put(TRAIT_ID, true);
        Map<ResourceLocation, Object> state = new HashMap<>();
        state.put(STATE_ID, "initial");
        return new BulletSnapshot(stats, traits, damageType, null, null, null, state);
    }

    @Test
    void recordCopiesCallerSnapshotAndExposesReadOnlyView() {
        Holder<DamageType> originalDamage = damageHolder("test:original");
        Holder<DamageType> changedDamage = damageHolder("test:changed");
        BulletSnapshot source = populatedSnapshot(originalDamage);
        BulletRecord bullet = stubbedFactory().createAndRegister(
                manager, null, RegistryAccess.EMPTY, Vec3.ZERO, new Vec3(1, 0, 0), source, null, null);

        org.yanbwe.modularshoot.api.BulletSnapshot view = bullet.getSnapshot();
        assertNotSame(source, view, "the handle must not expose the caller's snapshot instance");
        assertEquals(1.5, view.getStat(STAT_ID));
        assertTrue(view.getTrait(TRAIT_ID));
        assertEquals("initial", view.<String>getState(STATE_ID));
        assertSame(originalDamage, view.getDamageType());

        source.setStat(STAT_ID, 99.0);
        source.setTrait(TRAIT_ID, false);
        source.setState(STATE_ID, "mutated");
        source.setDamageType(changedDamage);

        assertEquals(1.5, view.getStat(STAT_ID), "later caller stat writes must not reach the bullet");
        assertTrue(view.getTrait(TRAIT_ID), "later caller trait writes must not reach the bullet");
        assertEquals("initial", view.<String>getState(STATE_ID), "later caller state writes must not reach the bullet");
        assertSame(originalDamage, view.getDamageType(), "later caller damage-type writes must not reach the bullet");

        assertThrows(UnsupportedOperationException.class, () -> view.getStats().put(STAT_ID, 5.0),
                "the view's stats map must be unmodifiable");
        assertThrows(UnsupportedOperationException.class, () -> view.getTraits().put(TRAIT_ID, false),
                "the view's traits map must be unmodifiable");

        BulletSnapshot independent = (BulletSnapshot) view.copy();
        assertNotSame(view, independent);
        independent.setStat(STAT_ID, 7.0);
        independent.setTrait(TRAIT_ID, false);
        independent.setState(STATE_ID, "copy-only");
        independent.setDamageType(changedDamage);
        assertEquals(1.5, view.getStat(STAT_ID), "mutating a copy must not reach the in-flight bullet");
        assertTrue(view.getTrait(TRAIT_ID));
        assertEquals("initial", view.<String>getState(STATE_ID));
        assertSame(originalDamage, view.getDamageType());
    }

    @Test
    void twoBulletsFromSameSnapshotDoNotShareCollections() throws Exception {
        Holder<DamageType> originalDamage = damageHolder("test:original");
        Holder<DamageType> changedDamage = damageHolder("test:changed");
        BulletSnapshot source = populatedSnapshot(originalDamage);
        BulletFactory factory = stubbedFactory();
        BulletRecord first = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, Vec3.ZERO, new Vec3(1, 0, 0), source, null, null);
        BulletRecord second = factory.createAndRegister(
                manager, null, RegistryAccess.EMPTY, Vec3.ZERO, new Vec3(1, 0, 0), source, null, null);

        assertNotSame(first.getSnapshot(), second.getSnapshot());
        assertNotSame(first.getSnapshot().getStats(), second.getSnapshot().getStats(),
                "each bullet must own a distinct stats map");
        assertNotSame(first.getSnapshot().getTraits(), second.getSnapshot().getTraits(),
                "each bullet must own a distinct traits map");

        var snapshotField = BulletRecord.class.getDeclaredField("snapshot");
        snapshotField.setAccessible(true);
        BulletSnapshot firstInternal = (BulletSnapshot) snapshotField.get(first);
        BulletSnapshot secondInternal = (BulletSnapshot) snapshotField.get(second);
        assertNotSame(firstInternal, secondInternal);

        firstInternal.setStat(STAT_ID, 42.0);
        firstInternal.setTrait(TRAIT_ID, false);
        firstInternal.setState(STATE_ID, "first-only");
        firstInternal.setDamageType(changedDamage);

        assertEquals(42.0, first.getSnapshot().getStat(STAT_ID), "sanity: the first bullet changed");
        assertEquals(1.5, second.getSnapshot().getStat(STAT_ID), "second bullet keeps its own stats");
        assertTrue(second.getSnapshot().getTrait(TRAIT_ID), "second bullet keeps its own traits");
        assertEquals("initial", second.getSnapshot().<String>getState(STATE_ID),
                "second bullet keeps its own state map");
        assertSame(originalDamage, second.getSnapshot().getDamageType(),
                "second bullet keeps its own damage type");
    }

    @Test
    void builderChangesAfterBuildDoNotReachInFlightBullet() {
        Holder<DamageType> originalDamage = damageHolder("test:original");
        Holder<DamageType> changedDamage = damageHolder("test:changed");
        BulletSnapshotBuilder builder = new BulletSnapshotBuilder()
                .stat(STAT_ID, 1.5)
                .trait(TRAIT_ID, true)
                .state(STATE_ID, "initial")
                .damageType(originalDamage);
        BulletSnapshot built = builder.build();
        BulletRecord bullet = stubbedFactory().createAndRegister(
                manager, null, RegistryAccess.EMPTY, Vec3.ZERO, new Vec3(1, 0, 0), built, null, null);

        builder.stat(STAT_ID, 99.0).trait(TRAIT_ID, false).state(STATE_ID, "changed").damageType(changedDamage);
        built.setStat(STAT_ID, 77.0);

        assertEquals(1.5, bullet.getSnapshot().getStat(STAT_ID));
        assertTrue(bullet.getSnapshot().getTrait(TRAIT_ID));
        assertEquals("initial", bullet.getSnapshot().<String>getState(STATE_ID));
        assertSame(originalDamage, bullet.getSnapshot().getDamageType());
    }
}
