package org.yanbwe.modularshoot.state;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;

/**
 * Type-safe read/write view over a {@link Player}'s per-player state payload.
 *
 * <p>This is the per-player counterpart to {@code GunState}: the two share an
 * identical method surface,
 * differing only in the owning object ({@link Player} vs an
 * {@link net.minecraft.world.item.ItemStack}) and the ownership domain
 * enforced on lookup ({@link StateDomain#PLAYER} vs {@link StateDomain#GUN}).
 *
 * <p>State is persisted on the player through the
 * {@link ModularShootAttachmentTypes#PLAYER_STATE} NeoForge
 * {@link net.neoforged.neoforge.attachment.AttachmentType}, which wraps a
 * {@link PlayerStateData}. Reads delegate to
 * {@link PlayerStateData#getStateValue} and writes produce a new immutable
 * {@link PlayerStateData} via {@link PlayerStateData#withStateValue} that is
 * stored back with {@link Player#setData}. Per NeoForge {@code getData}
 * semantics the attachment is created on first access, so the payload is
 * always present (unlike the optional {@code GunData} component on a gun
 * stack).</p>
 *
 * <p><strong>错误处理</strong> — getters remain total and return the type's
 * zero value for an unregistered id, a non-{@link StateDomain#PLAYER} domain
 * or a mismatched accessor, emitting one rate-limited {@code WARN} through
 * {@link StateWarnLogger}. Typed writes and {@link #clearState} return an
 * {@link ApiResult}: a rejected operation leaves the player data unchanged
 * and reports {@link ApiErrorCode#STATE_NOT_REGISTERED},
 * {@link ApiErrorCode#WRONG_DOMAIN}, {@link ApiErrorCode#TYPE_MISMATCH} or
 * {@link ApiErrorCode#INVALID_VALUE} with a localizable message. Same-value
 * writes and clearing an absent/default-valued key return success without
 * writing.</p>
 *
 * <p>The zero values are: {@code int→0}, {@code long→0L},
 * {@code double→0.0}, {@code float→0.0f}, {@code boolean→false},
 * {@code String→""}, {@code UUID→null}.</p>
 *
 * <p>Instances are lightweight value views; they are not cached and may be
 * created freely via {@link #of}.</p>
 *
 * <p><strong>同步节流</strong> — genuine writes still call
 * {@link Player#setData} immediately so local reads and NBT persistence stay
 * correct, but the {@code PLAYER_STATE} attachment is no longer auto-synced to
 * clients on every {@code setData}. Instead the write path flags the player
 * through {@link PlayerStateThrottleManager#markDirty}; the throttled flush
 * (at most once per {@link PlayerStateThrottleManager#THROTTLE_INTERVAL_TICKS}
 * ticks) is driven by {@link PlayerStateSyncTickHandler}. Same-value writes are
 * short-circuited by {@link #writeIfChanged} and therefore never reach
 * {@code setData} nor {@code markDirty}.</p>
 *
 * @see StateRegistry
 * @see PlayerStateData
 * @see ModularShootAttachmentTypes#PLAYER_STATE
 */
public final class PlayerState implements org.yanbwe.modularshoot.api.PlayerStateView {
    private final Player player;
    private final RegistryAccess registryAccess;

    private PlayerState(Player player, RegistryAccess registryAccess) {
        this.player = player;
        this.registryAccess = registryAccess;
    }

    /**
     * Creates a {@link PlayerState} view over the given player, deriving the
     * {@link RegistryAccess} from the player itself.
     *
     * @param player the player whose state is read/written
     * @return a new {@link PlayerState}
     */
    public static PlayerState of(Player player) {
        Objects.requireNonNull(player, "player");
        return new PlayerState(player, player.registryAccess());
    }

    /**
     * Creates a {@link PlayerState} view over the given player using an
     * explicit {@link RegistryAccess}.
     *
     * <p>Package-private: external callers should prefer {@link #of(Player)}
     * which derives the registry view from the player. This overload is retained for internal
     * state-package classes that already hold a {@link RegistryAccess}.</p>
     *
     * @param player         the player whose state is read/written
     * @param registryAccess the runtime registry view
     * @return a new {@link PlayerState}
     */
    static PlayerState of(Player player, RegistryAccess registryAccess) {
        return new PlayerState(player, registryAccess);
    }

    // ------------------------------------------------------------------
    // Typed get accessors
    // ------------------------------------------------------------------

    /**
     * Reads an {@code int}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code 0} on any access error
     */
    public int getInt(ResourceLocation stateId) {
        final Integer value = getTypedValue(stateId, StateValueType.INT, Integer.class);
        return value != null ? value : 0;
    }

    /**
     * Reads a {@code long}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code 0L} on any access error
     */
    public long getLong(ResourceLocation stateId) {
        final Long value = getTypedValue(stateId, StateValueType.LONG, Long.class);
        return value != null ? value : 0L;
    }

    /**
     * Reads a {@code double}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code 0.0} on any access error
     */
    public double getDouble(ResourceLocation stateId) {
        final Double value = getTypedValue(stateId, StateValueType.DOUBLE, Double.class);
        return value != null ? value : 0.0;
    }

    /**
     * Reads a {@code float}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code 0.0f} on any access error
     */
    public float getFloat(ResourceLocation stateId) {
        final Float value = getTypedValue(stateId, StateValueType.FLOAT, Float.class);
        return value != null ? value : 0.0f;
    }

    /**
     * Reads a {@code boolean}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code false} on any access error
     */
    public boolean getBoolean(ResourceLocation stateId) {
        final Boolean value = getTypedValue(stateId, StateValueType.BOOLEAN, Boolean.class);
        return value != null ? value : false;
    }

    /**
     * Reads a {@code String}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code ""} on any access error
     */
    public String getString(ResourceLocation stateId) {
        final String value = getTypedValue(stateId, StateValueType.STRING, String.class);
        return value != null ? value : "";
    }

    /**
     * Reads a {@code UUID}-typed per-player state.
     *
     * @param stateId the state id to read
     * @return the stored value, or {@code null} on any access error or when
     *         the state holds the UUID zero value
     */
    @Nullable
    public UUID getUuid(ResourceLocation stateId) {
        return getTypedValue(stateId, StateValueType.UUID, UUID.class);
    }

    // ------------------------------------------------------------------
    // Typed set accessors
    // ------------------------------------------------------------------

    /**
     * Writes an {@code int}-typed per-player state.
     *
     * @param stateId the state id to write
     * @param value   the value to write
     */
    @Override
    public ApiResult<Void> setInt(ResourceLocation stateId, int value) {
        return setTypedValue(stateId, StateValueType.INT, value);
    }

    /**
     * Writes a {@code long}-typed per-player state.
     *
     * @param stateId the state id to write
     * @param value   the value to write
     */
    @Override
    public ApiResult<Void> setLong(ResourceLocation stateId, long value) {
        return setTypedValue(stateId, StateValueType.LONG, value);
    }

    /**
     * Writes a {@code double}-typed per-player state.
     *
     * @param stateId the state id to write
     * @param value   the value to write
     */
    @Override
    public ApiResult<Void> setDouble(ResourceLocation stateId, double value) {
        return setTypedValue(stateId, StateValueType.DOUBLE, value);
    }

    /**
     * Writes a {@code float}-typed per-player state.
     *
     * @param stateId the state id to write
     * @param value   the value to write
     */
    @Override
    public ApiResult<Void> setFloat(ResourceLocation stateId, float value) {
        return setTypedValue(stateId, StateValueType.FLOAT, value);
    }

    /**
     * Writes a {@code boolean}-typed per-player state.
     *
     * @param stateId the state id to write
     * @param value   the value to write
     */
    @Override
    public ApiResult<Void> setBoolean(ResourceLocation stateId, boolean value) {
        return setTypedValue(stateId, StateValueType.BOOLEAN, value);
    }

    /**
     * Writes a {@code String}-typed per-player state. A {@code null} value is
     * treated as the zero value {@code ""}.
     *
     * @param stateId the state id to write
     * @param value   the value to write; {@code null} is coerced to {@code ""}
     */
    @Override
    public ApiResult<Void> setString(ResourceLocation stateId, @Nullable String value) {
        return setTypedValue(stateId, StateValueType.STRING, value == null ? "" : value);
    }

    /**
     * Writes a {@code UUID}-typed per-player state. {@code null} is the valid
     * UUID zero value and clears any stored reference.
     *
     * @param stateId the state id to write
     * @param value   the value to write; {@code null} is allowed
     */
    @Override
    public ApiResult<Void> setUuid(ResourceLocation stateId, @Nullable UUID value) {
        return setTypedValue(stateId, StateValueType.UUID, value);
    }

    // ------------------------------------------------------------------
    // Generic accessors
    // ------------------------------------------------------------------

    /**
     * Checks whether a state id has a non-default value stored on this player.
     *
     * <p>Returns {@code false} when the id is unregistered, belongs to a
     * non-{@link StateDomain#PLAYER} domain, or the stored value equals the
     * registry's {@link StateDefinition#defaultValue()}.</p>
     *
     * @param stateId the state id to test
     * @return {@code true} if a value distinct from the default is stored
     */
    public boolean hasState(ResourceLocation stateId) {
        final Optional<StateDefinition> opt = StateRegistry.getState(registryAccess, stateId);
        if (opt.isEmpty()) {
            return false;
        }
        final StateDefinition def = opt.get();
        if (def.domain() != StateDomain.PLAYER) {
            return false;
        }
        final Object value = currentPlayerData().getStateValue(stateId, registryAccess);
        return !Objects.equals(value, def.defaultValue());
    }

    /**
     * Removes a state key from this player, restoring it to its default value
     * on the next read.
     *
     * <p>The id must be registered in the {@link StateDomain#PLAYER} domain;
     * otherwise the call fails with {@link ApiErrorCode#STATE_NOT_REGISTERED}
     * or {@link ApiErrorCode#WRONG_DOMAIN} and does not modify the player. The
     * registered value type is not checked because removal is type-agnostic.
     * Removing an absent or default-valued key returns success without a
     * write.</p>
     *
     * <p><strong>Short-circuit:</strong> consistent with
     * the same-value short-circuit in {@link #setTypedValue}, clearing a key
     * that is absent or already holds the default value — where removal would
     * not change the next read — skips {@link Player#setData} and
     * {@link #markDirtyIfServer()} entirely, avoiding a redundant write and a
     * spurious throttled sync.</p>
     *
     * @param stateId the state id to remove
     * @return the clear result; failures carry a code and leave state unchanged
     */
    @Override
    public ApiResult<Void> clearState(ResourceLocation stateId) {
        Objects.requireNonNull(stateId, "stateId");
        final Optional<StateDefinition> opt = StateRegistry.getState(registryAccess, stateId);
        if (opt.isEmpty()) {
            StateWarnLogger.warnUnregistered(stateId);
            return ApiResult.failure(ApiErrorCode.STATE_NOT_REGISTERED,
                    Component.translatable("modularshoot.api.error.state_not_registered", stateId.toString()));
        }
        final StateDefinition def = opt.get();
        if (def.domain() != StateDomain.PLAYER) {
            StateWarnLogger.warnDomainMismatch(stateId, StateDomain.PLAYER, def.domain());
            return ApiResult.failure(ApiErrorCode.WRONG_DOMAIN,
                    Component.translatable("modularshoot.api.error.wrong_domain", stateId.toString()));
        }
        final PlayerStateData current = currentPlayerData();
        // 键不存在（读取已得默认值）或值已是默认值时，清除不产生任何实际
        // 变化——与 setTypedValue 的同值短路保持一致，跳过 setData 与
        // markDirty。
        if (shouldSkipClear(current, stateId, registryAccess)) {
            return ApiResult.success();
        }
        final PlayerStateData newData = current.clearStateValue(stateId);
        player.setData(ModularShootAttachmentTypes.PLAYER_STATE.get(), newData);
        markDirtyIfServer();
        return ApiResult.success();
    }

    /**
     * Decides whether {@link #clearState} would be a no-op because the key is
     * absent (already reading the registry default) or already holds the
     * default value.
     *
     * <p>Used both by {@link #clearState} (to skip {@code setData} and
     * {@code markDirty} on a no-op clear) and by headless unit tests, which
     * assert the short-circuit decision without constructing a real
     * {@link Player}. When {@code true}, removing the key would not
     * change the next read, so the write-back path is skipped entirely.</p>
     *
     * @param data           the current per-player payload (never {@code null})
     * @param stateId        the state id to clear
     * @param registryAccess the runtime registry view
     * @return {@code true} when the key is absent or holds the default value
     *         (clearing is a no-op); {@code false} when a genuine value exists
     */
    static boolean shouldSkipClear(
            PlayerStateData data, ResourceLocation stateId, RegistryAccess registryAccess) {
        final Object currentValue = data.getStateValue(stateId, registryAccess);
        final Object defaultOrNull = StateRegistry.getState(registryAccess, stateId)
                .map(StateDefinition::defaultValue)
                .orElse(null);
        return Objects.equals(currentValue, defaultOrNull);
    }

    // ------------------------------------------------------------------
    // Shared internals
    // ------------------------------------------------------------------

    /**
     * Validates that {@code stateId} is registered, belongs to the
     * {@link StateDomain#PLAYER} domain, and is declared with the requested
     * {@link StateValueType}.
     *
     * <p>On any mismatch a single rate-limited {@code WARN} is emitted via
     * {@link StateWarnLogger} and {@code null} is returned so the getter can
     * substitute its zero value. Typed writes use result-returning validation
     * so the exact {@link ApiErrorCode} is preserved.</p>
     *
     * @param stateId       the state id to validate
     * @param requestedType the {@link StateValueType} the accessor expects
     * @return the matching {@link StateDefinition}, or {@code null} on any
     *         validation failure
     */
    @Nullable
    private StateDefinition validateState(ResourceLocation stateId, StateValueType requestedType) {
        final Optional<StateDefinition> opt = StateRegistry.getState(registryAccess, stateId);
        if (opt.isEmpty()) {
            StateWarnLogger.warnUnregistered(stateId);
            return null;
        }
        final StateDefinition def = opt.get();
        if (def.domain() != StateDomain.PLAYER) {
            StateWarnLogger.warnDomainMismatch(stateId, StateDomain.PLAYER, def.domain());
            return null;
        }
        if (def.valueType() != requestedType) {
            StateWarnLogger.warnTypeMismatch(stateId, def.valueType(), javaClassOf(requestedType));
            return null;
        }
        return def;
    }

    /**
     * Reads, type-checks, and casts a state value.
     *
     * <p>Validation failures yield {@code null} so each typed getter can
     * substitute its own zero value. A defensive runtime type check guards
     * against inconsistent stored data.</p>
     *
     * @param stateId       the state id to read
     * @param requestedType the declared type the accessor expects
     * @param valueClass    the Java class to cast the decoded value to
     * @param <T>           the Java value type
     * @return the decoded and cast value, or {@code null} on any failure
     *         (including the UUID zero value)
     */
    @Nullable
    private <T> T getTypedValue(ResourceLocation stateId, StateValueType requestedType, Class<T> valueClass) {
        final StateDefinition def = validateState(stateId, requestedType);
        if (def == null) {
            return null;
        }
        final Object raw = currentPlayerData().getStateValue(stateId, registryAccess);
        if (raw == null) {
            return null; // valid UUID zero value; other types never decode to null
        }
        if (!valueClass.isInstance(raw)) {
            StateWarnLogger.warnTypeMismatch(stateId, def.valueType(), raw.getClass());
            return null;
        }
        return valueClass.cast(raw);
    }

    /**
     * Validates and writes a state value, persisting the updated
     * {@link PlayerStateData} back onto the player.
     *
     * <p>Validation failures return a failed {@link ApiResult} without
     * modifying the player. An unexpected codec rejection is converted to
     * {@link ApiErrorCode#INVALID_VALUE} and logged; it is never swallowed.</p>
     *
     * <p><strong>同步节流：</strong> the {@code setData} writer is
     * chained with {@link #markDirtyIfServer()} so a genuine change schedules a
     * throttled client sync instead of NeoForge's automatic per-{@code setData}
     * attachment sync (which has been removed from
     * {@link ModularShootAttachmentTypes#PLAYER_STATE}). Same-value writes are
     * short-circuited by {@link #writeIfChanged} and never reach this writer.</p>
     *
     * @param stateId       the state id to write
     * @param requestedType the declared type the accessor expects
     * @param value         the value to write; {@code null} is only valid for UUID
     * @return the write result with a code and message on failure
     */
    @Override
    public ApiResult<Void> setTypedValue(ResourceLocation stateId, StateValueType requestedType, @Nullable Object value) {
        Objects.requireNonNull(stateId, "stateId");
        Objects.requireNonNull(requestedType, "requestedType");
        final Optional<StateDefinition> opt = StateRegistry.getState(registryAccess, stateId);
        if (opt.isEmpty()) {
            StateWarnLogger.warnUnregistered(stateId);
            return ApiResult.failure(ApiErrorCode.STATE_NOT_REGISTERED,
                    Component.translatable("modularshoot.api.error.state_not_registered", stateId.toString()));
        }
        final StateDefinition def = opt.get();
        if (def.domain() != StateDomain.PLAYER) {
            StateWarnLogger.warnDomainMismatch(stateId, StateDomain.PLAYER, def.domain());
            return ApiResult.failure(ApiErrorCode.WRONG_DOMAIN,
                    Component.translatable("modularshoot.api.error.wrong_domain", stateId.toString()));
        }
        if (def.valueType() != requestedType) {
            StateWarnLogger.warnTypeMismatch(stateId, def.valueType(), javaClassOf(requestedType));
            return ApiResult.failure(ApiErrorCode.TYPE_MISMATCH,
                    Component.translatable("modularshoot.api.error.type_mismatch", stateId.toString()));
        }
        if (!StateValueCodecs.isTypeMatch(requestedType, value)) {
            StateWarnLogger.warnTypeMismatch(stateId, requestedType, value == null ? null : value.getClass());
            return ApiResult.failure(ApiErrorCode.INVALID_VALUE,
                    Component.translatable("modularshoot.api.error.invalid_value", stateId.toString()));
        }
        return writeIfChanged(currentPlayerData(), stateId, requestedType, registryAccess, value,
                newData -> {
                    player.setData(ModularShootAttachmentTypes.PLAYER_STATE.get(), newData);
                    markDirtyIfServer();
                });
    }

    /**
     * Flags the wrapped player for a throttled synchronization on the server.
     *
     * <p>No-op on the client (there is no server tick handler to flush it,
     * and client-side writes should not accumulate throttle entries). The
     * {@link PlayerStateThrottleManager} is a server-side runtime map.</p>
     */
    private void markDirtyIfServer() {
        if (player instanceof ServerPlayer) {
            PlayerStateThrottleManager.getInstance().markDirty(player.getUUID());
        }
    }

    /**
     * Persists a single state value only when it actually changed, otherwise
     * short-circuits without invoking {@code writer}.
     *
     * <p>This is the extractable core of {@link #setTypedValue}: it takes the
     * current payload and a {@code writer} callback so the same-value
     * short-circuit gate can be tested (and the {@code setData} write-back
     * asserted absent) without constructing a real {@link Player}
     * (3.1). In production {@code writer}
     * installs the new payload back onto the player via
     * {@link Player#setData}; tests provide a recording writer.</p>
     *
     * <p><strong>行为变化（同值短路）</strong> — when the decoded stored value
     * equals the value being written, the writer is <em>not</em> invoked and no
     * new payload is produced. Consequently writing a key's default value to an
     * <em>absent</em> key (where the decoded value already equals that default)
     * no longer persists an explicit entry, whereas before the short-circuit it
     * did. Reads are unaffected (absent + default decode to the same value).
     * This matches {@code GunState#setTypedValue}'s existing same-value
     * short-circuit semantics.</p>
     *
     * @param data           the current per-player payload (never {@code null})
     * @param stateId        the state id to write
     * @param requestedType  the declared type the accessor expects (used for
     *                       the type-mismatch {@code WARN})
     * @param registryAccess the runtime registry view
     * @param value          the value to write; {@code null} is only valid for UUID
     * @param writer         invoked exactly once with the new payload when the
     *                       value differs; never invoked when short-circuited
     * @return success for an applied or short-circuited write; a failure with
     *         {@link ApiErrorCode#INVALID_VALUE} when the codec rejects the value
     */
    static ApiResult<Void> writeIfChanged(PlayerStateData data, ResourceLocation stateId,
            StateValueType requestedType, RegistryAccess registryAccess, @Nullable Object value,
            java.util.function.Consumer<PlayerStateData> writer) {
        // 值未变化 → 跳过整次写路径（深层拷贝 + attachment setData + 网络同步）。
        // 与 GunState 一致的同值短路：高频写相同值（heat 累积等）若每 tick 写相同
        // 值，此检查将其降为零成本；值确实变化时才走完整写路径（与
        // GunState#setTypedValue 的 Objects.equals 短路保持一致），并在此之后
        // 由调用方标记 dirty 以进入节流同步。
        final Object previous = data.getStateValue(stateId, registryAccess);
        if (Objects.equals(previous, value)) {
            return ApiResult.success();
        }
        try {
            final PlayerStateData newData = data.withStateValue(stateId, value, registryAccess);
            writer.accept(newData);
            return ApiResult.success();
        } catch (IllegalArgumentException ex) {
            StateWarnLogger.warnTypeMismatch(stateId, requestedType, value == null ? null : value.getClass());
            return ApiResult.failure(ApiErrorCode.INVALID_VALUE,
                    Component.translatable("modularshoot.api.error.invalid_value", stateId.toString()));
        }
    }

    /**
     * Returns the {@link PlayerStateData} currently attached to the wrapped
     * player.
     *
     * <p>Per NeoForge {@code getData} semantics the attachment is created on
     * first access, so this never returns {@code null} (unlike the optional
     * {@code GunData} component on a gun stack).</p>
     *
     * @return the current per-player state payload (never {@code null})
     */
    private PlayerStateData currentPlayerData() {
        return player.getData(ModularShootAttachmentTypes.PLAYER_STATE.get());
    }

    /**
     * Maps a {@link StateValueType} to its corresponding Java wrapper class,
     * used to produce meaningful type-mismatch warnings.
     *
     * @param type the declared value type
     * @return the matching Java class
     */
    private static Class<?> javaClassOf(StateValueType type) {
        return switch (type) {
            case INT -> Integer.class;
            case LONG -> Long.class;
            case DOUBLE -> Double.class;
            case FLOAT -> Float.class;
            case BOOLEAN -> Boolean.class;
            case STRING -> String.class;
            case UUID -> UUID.class;
        };
    }
}
