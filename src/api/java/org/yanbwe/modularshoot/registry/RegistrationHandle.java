package org.yanbwe.modularshoot.registry;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Handle for one public API registration.
 *
 * <p>A handle is returned by the registry registration methods and allows the
 * registrant to withdraw or update the registration:</p>
 * <ul>
 *   <li>{@link #unregister()} removes the registration from its source and
 *       advances {@link DefinitionGeneration}. It is idempotent: a second call
 *       (or a call on a handle that was superseded by a later registration of
 *       the same id) does nothing and returns {@code false}.</li>
 *   <li>{@link #refresh()} re-snapshots a provider registration and advances
 *       the generation when the new snapshot was taken. Handles for other
 *       sources have nothing to refresh and return {@code false}.</li>
 * </ul>
 *
 * <p>A provider definition is snapshotted at registration time; mutating the
 * map a provider returned afterwards has no effect until {@link #refresh()}
 * is called.</p>
 */
public final class RegistrationHandle {

    private final String registryName;
    private final @Nullable ResourceLocation id;
    private final DefinitionSource source;
    private final Runnable onUnregister;
    private final @Nullable BooleanSupplier onRefresh;
    private final AtomicBoolean active = new AtomicBoolean(true);

    public RegistrationHandle(String registryName, @Nullable ResourceLocation id,
            DefinitionSource source, Runnable onUnregister, @Nullable BooleanSupplier onRefresh) {
        this.registryName = Objects.requireNonNull(registryName, "registryName");
        this.id = id;
        this.source = Objects.requireNonNull(source, "source");
        this.onUnregister = Objects.requireNonNull(onUnregister, "onUnregister");
        this.onRefresh = onRefresh;
    }

    /**
     * Returns the registry name this registration belongs to, e.g.
     * {@code "guns"}.
     *
     * @return the registry name
     */
    public String registryName() {
        return registryName;
    }

    /**
     * Creates a handle for a simple (non-definition) extension registration
     * that is withdrawn by running {@code onUnregister}.
     */
    public static RegistrationHandle of(String registryName, @Nullable ResourceLocation id, Runnable onUnregister) {
        return new RegistrationHandle(registryName, id, DefinitionSource.JAVA_API, onUnregister, null);
    }

    /**
     * Returns the registered definition id, or {@code null} for a provider
     * registration (one provider may supply many ids).
     *
     * @return the definition id, or {@code null}
     */
    public @Nullable ResourceLocation id() {
        return id;
    }

    /**
     * Returns the source this registration contributes to.
     *
     * @return the definition source
     */
    public DefinitionSource source() {
        return source;
    }

    /**
     * Returns whether this registration is still in effect.
     *
     * @return {@code true} while the registration has not been unregistered
     *         or superseded
     */
    public boolean isActive() {
        return active.get();
    }

    /**
     * Removes this registration from its source and advances the definition
     * generation.
     *
     * @return {@code true} when this call removed the registration;
     *         {@code false} when the handle was already inactive
     */
    public boolean unregister() {
        if (!active.compareAndSet(true, false)) {
            return false;
        }
        onUnregister.run();
        return true;
    }

    /**
     * Re-reads the definitions of a provider registration.
     *
     * @return {@code true} when a fresh snapshot was taken (and the generation
     *         advanced); {@code false} for inactive handles, non-provider
     *         handles, or when the provider failed to supply a snapshot (the
     *         previous snapshot is kept)
     */
    public boolean refresh() {
        if (!active.get() || onRefresh == null) {
            return false;
        }
        return onRefresh.getAsBoolean();
    }

    /**
     * Marks this handle inactive without running the unregister callback,
     * used when a later registration of the same id supersedes it.
     */
    void deactivate() {
        active.set(false);
    }
}
