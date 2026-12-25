package org.yanbwe.modularshoot.api;

import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.state.StateValueType;

/**
 * View over the persistent state of one gun.
 *
 * <p>A view obtained from {@link ModularShootAPI#getState(ItemStack, Player)}
 * reads and writes the gun item stack. A view returned by
 * {@link ModularShootAPI#getSyncedClientGunState(Player)} is a detached,
 * read-only view of the client's synchronized state snapshot for the current
 * main-hand gun: getters return the synchronized values, and every write or
 * clear fails with {@link ApiErrorCode#READ_ONLY} without changing the
 * snapshot or the item stack.</p>
 *
 * <p>Typed writes and {@link #clearState(ResourceLocation)} return an
 * {@link ApiResult} and never fail silently. A rejected write leaves the gun
 * data unchanged. The failure code identifies the reason:
 * {@link ApiErrorCode#READ_ONLY} for a detached read-only view,
 * {@link ApiErrorCode#STATE_NOT_REGISTERED} for an unknown state id,
 * {@link ApiErrorCode#WRONG_DOMAIN} for a player-domain state,
 * {@link ApiErrorCode#TYPE_MISMATCH} when the requested type differs from the
 * registered type, {@link ApiErrorCode#INVALID_VALUE} when the runtime value
 * does not match the requested type, and
 * {@link ApiErrorCode#MISSING_GUN_DATA} when a writable stack carries no gun
 * data. A successful write returns success, including a same-value write that
 * needs no persistence; clearing an absent key is also a successful no-op.
 * Getters keep their total zero-value behaviour and report invalid reads
 * through rate-limited logs.</p>
 */
public interface GunState {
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
     * <p>Unregistered ids, ids of another domain, read-only views and stacks
     * without gun data fail with the corresponding error code and leave the
     * data unchanged. Clearing an absent key on a writable gun is a
     * successful no-op.</p>
     */
    ApiResult<Void> clearState(ResourceLocation stateId);

    long revision();
}
