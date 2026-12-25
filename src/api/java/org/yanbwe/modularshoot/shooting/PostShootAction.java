package org.yanbwe.modularshoot.shooting;

import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.BulletHandle;

/**
 * A side effect that a {@link ShootPredicate} defers until the shot has actually
 * been fired.
 *
 * <p>A predicate that both checks a resource and consumes it (for example an
 * ammunition check that should consume one round) returns the consumption as a
 * post-shoot action instead of mutating state while it is only being asked
 * whether the shot is allowed. Actions run only after every gate passed, the
 * cooldown was committed, {@code PreShootEvent} was not cancelled and all
 * pellets were registered. A rejected or cancelled shot never runs them.</p>
 *
 * <p>Actions run in list order on the server thread. An action that throws is
 * isolated and logged (rate-limited); the remaining actions still run.</p>
 */
@FunctionalInterface
public interface PostShootAction {

    /**
     * Executes this action for a successfully fired shot.
     *
     * @param player       the player who fired; never {@code null}
     * @param gun          the main-hand gun stack at the time of the shot; never
     *                     {@code null}
     * @param firedBullets the registered pellets of this shot in registration
     *                     order; unmodifiable, never {@code null}
     */
    void execute(Player player, ItemStack gun, List<BulletHandle> firedBullets);
}
