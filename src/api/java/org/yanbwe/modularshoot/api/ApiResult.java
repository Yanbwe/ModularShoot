package org.yanbwe.modularshoot.api;

import java.util.Objects;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable result of a public API operation: either a success carrying a
 * value (possibly {@code null} for {@code Void}) or a failure carrying a
 * stable {@link ApiErrorCode} and an optional player-facing message.
 *
 * @param <T> the success value type
 */
public final class ApiResult<T> {
    private final boolean success;
    private final @Nullable T value;
    private final @Nullable ApiErrorCode errorCode;
    private final @Nullable Component message;

    private ApiResult(boolean success, @Nullable T value, @Nullable ApiErrorCode errorCode,
            @Nullable Component message) {
        this.success = success;
        this.value = value;
        this.errorCode = errorCode;
        this.message = message;
    }

    public static <T> ApiResult<T> success(T value) {
        return new ApiResult<>(true, Objects.requireNonNull(value, "value"), null, null);
    }

    public static ApiResult<Void> success() {
        return new ApiResult<>(true, null, null, null);
    }

    public static <T> ApiResult<T> failure(ApiErrorCode errorCode, Component message) {
        Objects.requireNonNull(errorCode, "errorCode");
        return new ApiResult<>(false, null, errorCode, Objects.requireNonNull(message, "message"));
    }

    public static <T> ApiResult<T> failure(ApiErrorCode errorCode, String message) {
        Objects.requireNonNull(errorCode, "errorCode");
        return new ApiResult<>(false, null, errorCode, Component.literal(Objects.requireNonNull(message, "message")));
    }

    public static <T> ApiResult<T> failure(ApiErrorCode errorCode) {
        Objects.requireNonNull(errorCode, "errorCode");
        return new ApiResult<>(false, null, errorCode, null);
    }

    public boolean isSuccess() {
        return success;
    }

    public boolean isFailure() {
        return !success;
    }

    public Optional<T> value() {
        return Optional.ofNullable(value);
    }

    public @Nullable T valueOrNull() {
        return value;
    }

    public T orElseThrow() {
        if (!success) {
            throw new IllegalStateException("ApiResult failed: " + errorCode
                    + (message == null ? "" : " (" + message.getString() + ")"));
        }
        if (value == null) {
            throw new IllegalStateException("ApiResult has no value (Void success)");
        }
        return value;
    }

    public T orElse(T fallback) {
        return success && value != null ? value : fallback;
    }

    public @Nullable ApiErrorCode errorCode() {
        return errorCode;
    }

    public Optional<Component> message() {
        return Optional.ofNullable(message);
    }

    public @Nullable Component messageOrNull() {
        return message;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof ApiResult<?> other)) {
            return false;
        }
        return success == other.success && Objects.equals(value, other.value)
                && errorCode == other.errorCode && Objects.equals(message, other.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(success, value, errorCode, message);
    }

    @Override
    public String toString() {
        return success ? "ApiResult[success" + (value == null ? "" : ", value=" + value) + "]"
                : "ApiResult[failure, code=" + errorCode + ", message=" + (message == null ? null : message.getString()) + "]";
    }
}
