package org.yanbwe.modularshoot.api;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.state.StateValueType;

/**
 * Stable view over the persistent state of one player.
 *
 * <p>Typed writes and {@link #clearState(ResourceLocation)} never throw for
 * rejected state ids or values. They return an {@link ApiResult} that carries
 * a localizable message and one of {@link ApiErrorCode#STATE_NOT_REGISTERED},
 * {@link ApiErrorCode#WRONG_DOMAIN}, {@link ApiErrorCode#TYPE_MISMATCH} or
 * {@link ApiErrorCode#INVALID_VALUE}; a failed call leaves the player state
 * unchanged. Successful writes return a successful result, including a
 * same-value write that needs no persistence. Getters keep their total
 * zero-value behaviour and report invalid reads through rate-limited logs.</p>
 *
 * <p>{@link ApiErrorCode#READ_ONLY} and {@link ApiErrorCode#MISSING_GUN_DATA}
 * belong to gun state views; player state is always writable and its
 * attachment is always present.</p>
 */
public interface PlayerStateView {
    int getInt(ResourceLocation stateId);

    long getLong(ResourceLocation stateId);

    double getDouble(ResourceLocation stateId);

    float getFloat(ResourceLocation stateId);

    boolean getBoolean(ResourceLocation stateId);

    String getString(ResourceLocation stateId);

    UUID getUuid(ResourceLocation stateId);

    ApiResult<Void> setInt(ResourceLocation stateId, int value);

    ApiResult<Void> setLong(ResourceLocation stateId, long value);

    ApiResult<Void> setDouble(ResourceLocation stateId, double value);

    ApiResult<Void> setFloat(ResourceLocation stateId, float value);

    ApiResult<Void> setBoolean(ResourceLocation stateId, boolean value);

    ApiResult<Void> setString(ResourceLocation stateId, String value);

    ApiResult<Void> setUuid(ResourceLocation stateId, UUID value);

    /**
     * Writes a value with an explicit state type.
     *
     * <p>The registered definition's type must equal {@code type}
     * ({@link ApiErrorCode#TYPE_MISMATCH} otherwise), and the runtime value
     * must match that type ({@link ApiErrorCode#INVALID_VALUE} otherwise).
     * {@code null} is valid only for {@link StateValueType#UUID}.</p>
     */
    ApiResult<Void> setTypedValue(ResourceLocation stateId, StateValueType type, Object value);

    boolean hasState(ResourceLocation stateId);

    /**
     * Removes a stored state value, restoring the registered default.
     *
     * <p>Unregistered ids and ids of another domain fail without modifying
     * the player. Clearing an absent or default-valued key is a successful
     * no-op.</p>
     */
    ApiResult<Void> clearState(ResourceLocation stateId);
}
