package org.yanbwe.modularshoot.shooting;

import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Functional interface for custom shoot predicates.
 *
 * <p>Third-party mods register implementations of this interface via
 * {@link ShootPredicateRegistry#register(ShootPredicate)} to append bespoke
 * pre-shoot conditions such as ammo availability, heat build-up or cooldown
 * timers. All registered predicates run <strong>after</strong> the framework's
 * fire-rate control passes and <strong>before</strong> the
 * {@code PreShootEvent} is fired. The first predicate that returns a denied
 * {@link ShootDecision} aborts the shot and its reason is shown to the player
 * on the action bar.</p>

 * <p><strong>Deferred side effects</strong>: a predicate that must change state
 * only when the shot really happens (for example consuming ammunition) returns
 * those changes as {@link PostShootAction}s from an allowing decision. Actions
 * run only after the shot was successfully fired; a rejected shot or a shot
 * cancelled by {@code PreShootEvent} never runs them. Predicates themselves
 * should stay side-effect free: they may be called again for the same shot
 * attempt and must not mutate the player, the stack or global state.</p>

 * <p><strong>Responsibility split with {@code PreShootEvent}</strong>: use a
 * {@code ShootPredicate} when the blockage is tied to the player's or gun's
 * own state and the player should be told <em>why</em> the shot is blocked
 * (e.g. "out of ammo", "overheated"). Use {@code PreShootEvent} for
 * environmental or rule-based suppression that does not require a player-facing
 * explanation (e.g. "safe zone", "dimension gun ban"). Both mechanisms run on
 * every shot; predicates first, then the event.</p>

 * <p>A predicate that throws an exception or returns {@code null} is skipped
 * (logged through the shared rate-limited logger); it does not block later
 * predicates and does not deny the shot. The framework registers zero
 * predicates by default; the ammo system is intentionally left to third-party
 * mods.</p>
 */
@FunctionalInterface
public interface ShootPredicate {

    /**
     * Checks whether the given player may fire the given gun at this moment.
     *
     * @param player the player attempting to shoot; must not be {@code null}
     * @param gun    the gun item stack being fired; carries {@code gun_data}
     *               when it is a {@code modularshoot:gun} stack
     * @return {@link ShootDecision#permit()} to allow the shot,
     *         {@link ShootDecision#permit(java.util.List)} to allow it with
     *         post-shoot actions, or {@link ShootDecision#deny(String)} with a
     *         player-facing reason to abort it
     */
    ShootDecision test(Player player, ItemStack gun);
}
