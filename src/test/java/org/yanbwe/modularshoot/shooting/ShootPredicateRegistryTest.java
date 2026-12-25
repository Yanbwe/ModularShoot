package org.yanbwe.modularshoot.shooting;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.registry.RegistrationHandle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for {@link ShootPredicateRegistry} decision aggregation and for
 * {@link ShootDecision} / {@link PostShootAction} semantics (WP-03).
 *
 * <p>{@code evaluate} is the package-private pure seam behind {@code testAll};
 * the predicates used here ignore their player/stack arguments, so the tests
 * pass {@code null} stubs and never touch a Minecraft registry or item stack.</p>
 */
class ShootPredicateRegistryTest {

    private static final PostShootAction NOOP = (player, gun, bullets) -> {
    };

    @BeforeEach
    @AfterEach
    void cleanState() {
        RateLimitedLogger.resetForTests();
    }

    private static ShootDecision evaluate(ShootPredicate... predicates) {
        return ShootPredicateRegistry.evaluate(List.of(predicates), null, null);
    }

    @Test
    void noPredicatesAllowsWithoutPostActions() {
        ShootDecision decision = ShootPredicateRegistry.evaluate(List.of(), null, null);
        assertTrue(decision.allow());
        assertEquals(List.of(), decision.postActions());
        assertEquals("", decision.reason());
    }

    @Test
    void allowingPredicatesContributePostActionsInRegistrationOrder() {
        PostShootAction actionA = (pl, gun, bullets) -> {
        };
        PostShootAction actionB = (pl, gun, bullets) -> {
        };
        PostShootAction actionC = (pl, gun, bullets) -> {
        };
        ShootDecision decision = evaluate(
                (p, g) -> ShootDecision.permit(List.of(actionA)),
                (p, g) -> ShootDecision.ALLOW,
                (p, g) -> ShootDecision.permit(List.of(actionB, actionC)));

        assertTrue(decision.allow());
        assertEquals(List.of(actionA, actionB, actionC), decision.postActions(),
                "post-actions from every allowing predicate are collected in order");
        assertEquals("", decision.reason());
    }

    @Test
    void firstDenialShortCircuitsLaterPredicates() {
        AtomicInteger laterCalls = new AtomicInteger();
        ShootDecision decision = evaluate(
                (p, g) -> ShootDecision.deny("lang:modularshoot.shoot.error.no_ammo"),
                (p, g) -> {
                    laterCalls.incrementAndGet();
                    return ShootDecision.ALLOW;
                });

        assertFalse(decision.allow());
        assertEquals("lang:modularshoot.shoot.error.no_ammo", decision.reason());
        assertEquals(0, laterCalls.get(), "predicates after the first denial must not run");
        assertEquals(List.of(), decision.postActions());
    }

    @Test
    void throwingPredicateIsSkippedAndLaterPredicatesStillRun() {
        AtomicInteger laterCalls = new AtomicInteger();
        ShootDecision decision = evaluate(
                (p, g) -> {
                    throw new IllegalStateException("deliberate predicate failure");
                },
                (p, g) -> {
                    laterCalls.incrementAndGet();
                    return ShootDecision.permit(List.of(NOOP));
                });

        assertTrue(decision.allow(), "a throwing predicate must not deny the shot");
        assertEquals(1, laterCalls.get());
        assertEquals(List.of(NOOP), decision.postActions());
    }

    @Test
    void nullReturningPredicateIsSkipped() {
        ShootDecision allowed = evaluate((p, g) -> null, (p, g) -> ShootDecision.ALLOW);
        assertTrue(allowed.allow(), "a null decision is treated as absent");

        ShootDecision denied = evaluate((p, g) -> null, (p, g) -> ShootDecision.deny("blocked"));
        assertFalse(denied.allow(), "later predicates still decide when an earlier one returned null");
        assertEquals("blocked", denied.reason());
    }

    @Test
    void denialDropsPostActionsEvenIfPredicateSuppliedThem() {
        ShootDecision decision = evaluate(
                (p, g) -> new ShootDecision(false, List.of(NOOP), "denied with actions"));

        assertFalse(decision.allow());
        assertEquals(List.of(), decision.postActions());
        assertEquals("denied with actions", decision.reason());
    }

    @Test
    void errorThrownByPredicateIsNotSwallowed() {
        assertThrows(AssertionError.class, () -> evaluate((p, g) -> {
            throw new AssertionError("fatal");
        }));
    }

    @Test
    void testAllRejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> ShootPredicateRegistry.testAll(null, null),
                "a null player is rejected before any registry or item access");
    }

    @Test
    void shootDecisionCopiesActionsAndNormalisesNulls() {
        List<PostShootAction> mutable = new ArrayList<>();
        mutable.add(NOOP);
        ShootDecision decision = ShootDecision.permit(mutable);
        mutable.clear();
        assertEquals(List.of(NOOP), decision.postActions(), "post-actions are copied on construction");

        ShootDecision raw = new ShootDecision(true, null, null);
        assertEquals(List.of(), raw.postActions());
        assertEquals("", raw.reason());
        assertTrue(ShootDecision.permit(List.of()).postActions().isEmpty());
        assertEquals(ShootDecision.ALLOW, ShootDecision.permit());
    }

    @Test
    void registerReturnsHandleWhoseUnregisterRemovesThePredicate() {
        ShootPredicate predicate = (p, g) -> ShootDecision.ALLOW;
        int before = ShootPredicateRegistry.getPredicates().size();
        RegistrationHandle handle = ShootPredicateRegistry.register(predicate);
        assertTrue(handle.isActive());
        assertTrue(ShootPredicateRegistry.getPredicates().contains(predicate));
        assertEquals(before + 1, ShootPredicateRegistry.getPredicates().size());

        assertTrue(handle.unregister());
        assertFalse(handle.isActive());
        assertFalse(ShootPredicateRegistry.getPredicates().contains(predicate));
        assertEquals(before, ShootPredicateRegistry.getPredicates().size());
        assertFalse(handle.unregister(), "unregister is idempotent");
    }

    @Test
    void getPredicatesIsAnImmutableSnapshot() {
        List<ShootPredicate> snapshot = ShootPredicateRegistry.getPredicates();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.add((p, g) -> ShootDecision.ALLOW));
    }

    @Test
    void postShootActionReceivesPlayerGunAndBulletHandles() {
        List<BulletHandle> handles = List.of();
        List<Object> seen = new ArrayList<>();
        PostShootAction action = (player, gun, bullets) -> {
            seen.add(player);
            seen.add(gun);
            seen.add(bullets);
        };
        action.execute(null, null, handles);
        assertEquals(3, seen.size());
        assertNull(seen.get(0));
        assertNull(seen.get(1));
        assertEquals(handles, seen.get(2));
    }
}
