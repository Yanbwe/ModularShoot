package org.yanbwe.modularshoot.api;

import java.util.Objects;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Per-plugin result of a batch uninstall.
 *
 * <p>Exactly one of {@link #outcome()} and {@link #errorCode()} is non-null.
 * A successful item carries the removed plugin's {@link UninstallOutcome};
 * a failed item carries the {@link ApiErrorCode} and a localizable message
 * while the remaining plugins in the same batch are still processed.</p>
 *
 * @param outcome   the removal outcome on success, otherwise {@code null}
 * @param errorCode the failure code on failure, otherwise {@code null}
 * @param message   the user-facing failure message on failure, otherwise
 *                  {@code null}
 */
public record UninstallItemResult(
        @Nullable UninstallOutcome outcome,
        @Nullable ApiErrorCode errorCode,
        @Nullable Component message) {

    public UninstallItemResult {
        if ((outcome == null) == (errorCode == null)) {
            throw new IllegalArgumentException("exactly one of outcome or errorCode must be present");
        }
        if (errorCode != null && message == null) {
            throw new IllegalArgumentException("a failed uninstall item requires a message");
        }
    }

    /** Returns whether this item was removed. */
    public boolean success() {
        return outcome != null;
    }

    /** Creates a successful per-plugin result. */
    public static UninstallItemResult success(UninstallOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome");
        return new UninstallItemResult(outcome, null, null);
    }

    /** Creates a failed per-plugin result with a localizable message. */
    public static UninstallItemResult failure(ApiErrorCode errorCode, Component message) {
        Objects.requireNonNull(errorCode, "errorCode");
        Objects.requireNonNull(message, "message");
        return new UninstallItemResult(null, errorCode, message);
    }
}
