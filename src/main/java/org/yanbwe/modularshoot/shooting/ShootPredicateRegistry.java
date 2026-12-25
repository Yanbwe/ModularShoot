package org.yanbwe.modularshoot.shooting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;

/**
 * Registry and execution hub for {@link ShootPredicate}s.
 *
 * <p>Provides the extension point where third-party mods register bespoke
 * pre-shoot conditions (ammo, heat, ...). The framework itself registers zero
 * predicates by default.</p>
 *
 * <p>The predicate list is a {@link CopyOnWriteArrayList} so registration from
 * mod init threads and iteration from the server shoot path need no external
 * synchronisation.</p>
 */
public final class ShootPredicateRegistry {

    private static final CopyOnWriteArrayList<ShootPredicate> PREDICATES = new CopyOnWriteArrayList<>();

    private ShootPredicateRegistry() {
    }

    /**
     * Registers a custom shoot predicate. Registration is idempotent for the same
     * instance (identity unless the predicate defines {@code equals}).
     *
     * @param predicate the predicate to register; must not be {@code null}
     */
    public static org.yanbwe.modularshoot.registry.RegistrationHandle register(ShootPredicate predicate) {
        Objects.requireNonNull(predicate, "predicate");
        PREDICATES.addIfAbsent(predicate);
        return org.yanbwe.modularshoot.registry.RegistrationHandle.of("shoot_predicates", null, () -> PREDICATES.remove(predicate));
    }

    /**
     * Returns the registered predicates.
     *
     * @return an immutable copy of the current predicate list; never {@code null}
     */
    public static List<ShootPredicate> getPredicates() {
        return Collections.unmodifiableList(new ArrayList<>(PREDICATES));
    }

    /**
     * Runs every registered predicate in registration order and aggregates the
     * decisions into one {@link ShootDecision}.
     *
     * <p>The first denying predicate short-circuits: its reason is returned and
     * no later predicate runs. Allowing predicates contribute their
     * {@link PostShootAction}s in registration order; the caller executes them
     * only after the shot was successfully fired. When no predicates are
     * registered the shot trivially passes.</p>
     *
     * <p>Every predicate is invoked through {@link ExtensionInvoker}: a predicate
     * that throws or returns {@code null} is logged (rate-limited) and skipped, so
     * it neither blocks later predicates nor denies the shot.</p>
     *
     * @param player the player attempting to shoot; must not be {@code null}
     * @param gun    the gun item stack being fired; must not be {@code null}
     * @return an allowing decision carrying all collected post-actions, or the
     *         first denying decision (whose reason is shown on the action bar)
     */
    public static ShootDecision testAll(Player player, ItemStack gun) {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(gun, "gun");
        return evaluate(PREDICATES, player, gun);
    }

    /**
     * Pure aggregation seam used by {@link #testAll} and by unit tests: runs
     * {@code predicates} in order against the supplied arguments. Arguments are
     * passed through untouched, so tests may use stub values for predicates
     * that do not inspect them.
     */
    static ShootDecision evaluate(List<ShootPredicate> predicates, Player player, ItemStack gun) {
        List<PostShootAction> postActions = null;
        for (ShootPredicate predicate : predicates) {
            ShootDecision decision = ExtensionInvoker.invoke(
                    "shoot_predicate:" + predicate.getClass().getName(),
                    () -> predicate.test(player, gun), ShootDecision.ALLOW);
            if (!decision.allow()) {
                return ShootDecision.deny(decision.reason());
            }
            if (!decision.postActions().isEmpty()) {
                if (postActions == null) {
                    postActions = new ArrayList<>();
                }
                postActions.addAll(decision.postActions());
            }
        }
        return postActions == null ? ShootDecision.ALLOW : ShootDecision.permit(postActions);
    }
}
