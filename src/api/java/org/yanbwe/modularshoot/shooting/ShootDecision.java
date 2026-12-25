package org.yanbwe.modularshoot.shooting;

import java.util.List;

/**
 * Result of one {@link ShootPredicate}: whether the shot is allowed, optional
 * actions to run after a successful shot, and the player-facing reason when the
 * shot is denied.
 *
 * <p>Use {@link #permit()}, {@link #permit(List)} or {@link #deny(String)} to
 * create decisions. The record is immutable; the post-action list is copied on
 * construction. A denied decision never executes its post-actions.</p>
 *
 * @param allow       {@code true} to allow the shot
 * @param postActions actions to run after the shot was successfully fired;
 *                    empty when none, never {@code null}
 * @param reason      player-facing denial reason when {@code allow} is
 *                    {@code false}; a {@code lang:} prefix is treated as a
 *                    translation key; empty when allowed
 */
public record ShootDecision(boolean allow, List<PostShootAction> postActions, String reason) {

    /** Shared decision allowing the shot without any post-action. */
    public static final ShootDecision ALLOW = new ShootDecision(true, List.of(), "");

    public ShootDecision {
        postActions = postActions == null ? List.of() : List.copyOf(postActions);
        reason = reason == null ? "" : reason;
    }

    /** Allows the shot without any post-action. */
    public static ShootDecision permit() {
        return ALLOW;
    }

    /** Allows the shot and runs {@code postActions} after it was fired. */
    public static ShootDecision permit(List<PostShootAction> postActions) {
        if (postActions == null || postActions.isEmpty()) {
            return ALLOW;
        }
        return new ShootDecision(true, postActions, "");
    }

    /** Denies the shot and shows {@code reason} to the player. */
    public static ShootDecision deny(String reason) {
        return new ShootDecision(false, List.of(), reason);
    }
}
