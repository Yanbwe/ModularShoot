package org.yanbwe.modularshoot.shooting;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.api.MutableBulletSnapshot;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pure-logic unit tests for {@link ShootEffectRegistry} (机制三 效果贡献者,
 * 规格 §5): registration-order execution, composition of public writable-view
 * mutations, pellet-context pass-through and the empty-registry no-op. Test
 * snapshots are created through the public API facade and written only through
 * {@link MutableBulletSnapshot}; no internal snapshot implementation is cast or
 * imported (设计文档 §子弹快照).
 *
 * <p>The registry is a static singleton shared across tests, so
 * {@link #clearRegistry()} resets it before every case (same pattern as
 * {@code DynamicOutlineTintRegistryTest}). Effects ignore the {@code player} /
 * {@code gun} parameters here ({@code null} is fine).</p>
 */
class ShootEffectRegistryTest {

    /** Per-bullet state key used to record execution-order markers. */
    private static final ResourceLocation MARKER = ResourceLocation.parse("modularshoot:marker");
    private static final ResourceLocation STAT = ResourceLocation.parse("modularshoot:test_stat");
    private static final ResourceLocation TRAIT = ResourceLocation.parse("modularshoot:test_trait");

    /** Builds an empty pellet view through the public API entry point. */
    private static MutableBulletSnapshot snapshot() {
        return (MutableBulletSnapshot) ModularShootAPI.createBulletSnapshot().build();
    }

    @BeforeEach
    void clearRegistry() {
        ShootEffectRegistry.clear();
    }

    // ------------------------------------------------------------------
    // 按注册顺序执行
    // ------------------------------------------------------------------

    @Test
    void effectsRunInRegistrationOrder() {
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) ->
                appendMarker(snapshot, "A"));
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) ->
                appendMarker(snapshot, "B"));

        MutableBulletSnapshot snapshot = snapshot();
        ShootEffectRegistry.applyEffects(null, null, snapshot, 0, 1);

        assertEquals("AB", snapshot.getState(MARKER),
                "effects execute in registration order and later effects see earlier mutations");
    }

    // ------------------------------------------------------------------
    // 公开可写视图上的属性/特性修改按注册顺序组合
    // ------------------------------------------------------------------

    @Test
    void effectsComposeStatAndTraitWritesThroughPublicApi() {
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            snapshot.setStat(STAT, 10.0);
            snapshot.setTrait(TRAIT, true);
        });
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            snapshot.multiplyStat(STAT, 2.5);
            snapshot.setStat(STAT, snapshot.getStat(STAT) + 1.0);
        });
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            snapshot.multiplyStat(STAT, 2.0);
            snapshot.setTrait(TRAIT, false);
        });

        MutableBulletSnapshot snapshot = snapshot();
        ShootEffectRegistry.applyEffects(null, null, snapshot, 0, 1);

        assertEquals(52.0, snapshot.getStat(STAT), 0.0,
                "(10 * 2.5 + 1) * 2 uses the public setStat/multiplyStat view in registration order");
        assertFalse(snapshot.getTrait(TRAIT),
                "a later effect observes and overwrites a trait set by an earlier effect");
    }

    // ------------------------------------------------------------------
    // pelletIndex / totalPellets 透传
    // ------------------------------------------------------------------

    @Test
    void applyEffectsPassesPelletContext() {
        int[] captured = {-1, -1};
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            captured[0] = pelletIndex;
            captured[1] = totalPellets;
        });

        ShootEffectRegistry.applyEffects(null, null, snapshot(), 1, 5);

        assertEquals(1, captured[0], "pelletIndex is passed through (0-based)");
        assertEquals(5, captured[1], "totalPellets is passed through");
    }

    // ------------------------------------------------------------------
    // 空注册表 no-op
    // ------------------------------------------------------------------

    @Test
    void noEffectsIsNoOp() {
        assertDoesNotThrow(() -> ShootEffectRegistry.applyEffects(null, null, snapshot(), 0, 1),
                "an empty registry must not throw");
    }

    // ------------------------------------------------------------------
    // 第三方回调异常隔离：坏 effect 被记录并跳过，其余 effect 照常执行
    // ------------------------------------------------------------------

    @Test
    void throwingEffectIsSkippedAndLaterEffectsStillRun() {
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            throw new IllegalStateException("deliberate test failure");
        });
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) ->
                appendMarker(snapshot, "A"));

        MutableBulletSnapshot snapshot = snapshot();
        assertDoesNotThrow(() -> ShootEffectRegistry.applyEffects(null, null, snapshot, 0, 1),
                "a throwing effect must not abort the per-pellet effect pipeline");
        assertEquals("A", snapshot.getState(MARKER),
                "the throwing effect is logged and skipped; the normal effect still runs");
    }

    @Test
    void throwingEffectBetweenNormalEffectsStillRunsTheRest() {
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) ->
                appendMarker(snapshot, "A"));
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) -> {
            throw new IllegalStateException("deliberate test failure");
        });
        ShootEffectRegistry.register((player, gun, snapshot, pelletIndex, totalPellets) ->
                appendMarker(snapshot, "B"));

        MutableBulletSnapshot snapshot = snapshot();
        ShootEffectRegistry.applyEffects(null, null, snapshot, 0, 1);

        assertEquals("AB", snapshot.getState(MARKER),
                "effects registered before and after the throwing one all still run");
    }

    /** Appends {@code mark} to the per-bullet state {@link #MARKER} chain. */
    private static void appendMarker(MutableBulletSnapshot snapshot, String mark) {
        String current = snapshot.getState(MARKER);
        snapshot.setState(MARKER, (current == null ? "" : current) + mark);
    }
}
