package org.yanbwe.modularshoot.registry;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.datapack.DiagnosticIssue;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.datapack.ValidationReport;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.state.StateDefinition;

/**
 * Unified definition resolution layer.
 *
 * <p>Every definition kind (guns, plugins, shooters, variants, states and
 * plugin types) is resolved from three sources:</p>
 * <ul>
 *   <li>{@link DefinitionSource#DATAPACK} &mdash; the dynamic registry loaded
 *       from datapack JSON, still the backing store for datapack entries;</li>
 *   <li>{@link DefinitionSource#JAVA_API} &mdash; definitions registered
 *       programmatically at mod initialisation;</li>
 *   <li>{@link DefinitionSource#PROVIDER} &mdash; definitions supplied by
 *       registered snapshot providers. {@code getDefinitions()} is the only
 *       provider contract: the returned map is copied when the provider is
 *       registered and re-read only by {@link RegistrationHandle#refresh()}.
 *       Provider definitions are enumerable, take part in conflict detection
 *       and advance the definition generation on registration, successful
 *       refresh and unregistration. There is no query-time definition
 *       provider mode; per-query dynamic values belong to
 *       {@link org.yanbwe.modularshoot.attribute.PlayerAttributeSourceProvider}.</li>
 * </ul>
 *
 * <p><b>Precedence.</b> For one id the winner is {@code JAVA_API > PROVIDER >
 * DATAPACK}. Within one source the later registration wins: a re-registered
 * Java API id replaces the previous value, and among providers the one
 * registered last wins. Every override is recorded as a {@code WARN}
 * {@link DiagnosticIssue} (code {@link DiagnosticIssue#CODE_SOURCE_CONFLICT})
 * in {@link ValidationReport#global()} with the id and the sources involved.
 * Conflicts are reported on registration/mutation, on resolution, and for
 * every datapack id when a reload is applied
 * ({@link #refreshDatapackConflicts}).</p>
 *
 * <p><b>Enumeration.</b> {@link #getAllIds(RegistryAccess, Kind)} returns the
 * union of all three sources; {@link #getAllIds(RegistryAccess, Kind,
 * DefinitionSource)} filters by one source. Consumers (creative tabs,
 * commands, binding validation, tooltips, sounds, extra values) resolve and
 * enumerate through this class only.</p>
 *
 * <p><b>Generation.</b> {@link DefinitionGeneration} advances on datapack
 * apply, Java API registration/unregistration and provider refresh /
 * unregistration. Derived caches include it in their keys.</p>
 *
 * <p>Traits, attribute metadata and item bindings stay plain datapack tables
 * without a resolver kind; they have no Java API or provider channel.</p>
 */
public final class DefinitionResolver {

    private DefinitionResolver() {
    }

    /** Resolver state for one definition kind. */
    public static final class Kind<T> {

        private final String name;
        private final ResourceKey<Registry<T>> registryKey;
        private final RegistryLookupCache<T> datapack = new RegistryLookupCache<>();
        private final Map<ResourceLocation, JavaEntry<T>> javaApi = new ConcurrentHashMap<>();
        private final List<ProviderEntry<T>> providers = new CopyOnWriteArrayList<>();
        private final Map<ResourceLocation, List<DiagnosticIssue>> conflicts = new ConcurrentHashMap<>();
        private final Object lock = new Object();
        private final AtomicLong sequence = new AtomicLong();
        private volatile @Nullable RegistryAccess lastAccess;

        private Kind(String name, ResourceKey<Registry<T>> registryKey) {
            this.name = Objects.requireNonNull(name, "name");
            this.registryKey = Objects.requireNonNull(registryKey, "registryKey");
        }

        /**
         * Returns the registry name of this kind, e.g. {@code "guns"}.
         *
         * @return the registry name
         */
        public String name() {
            return name;
        }

        /**
         * Returns the dynamic registry key datapack entries are loaded into.
         *
         * @return the registry key
         */
        public ResourceKey<Registry<T>> registryKey() {
            return registryKey;
        }

        // ---- Resolution ------------------------------------------------

        private Optional<ResolvedDefinition<T>> resolve(RegistryAccess access, ResourceLocation id) {
            Objects.requireNonNull(access, "access");
            Objects.requireNonNull(id, "id");
            lastAccess = access;
            T datapackValue = datapack.get(access, registryKey, id).orElse(null);
            JavaEntry<T> java = javaApi.get(id);
            ProviderHit<T> hit = java == null && providers.isEmpty() ? null : latestProvider(id);
            if (java != null || hit != null) {
                refreshConflicts(id, java, hit, datapackValue != null);
            }
            if (java != null) {
                return Optional.of(new ResolvedDefinition<>(id, java.value, DefinitionSource.JAVA_API));
            }
            if (hit != null) {
                return Optional.of(new ResolvedDefinition<>(id, hit.value, DefinitionSource.PROVIDER));
            }
            if (datapackValue != null) {
                return Optional.of(new ResolvedDefinition<>(id, datapackValue, DefinitionSource.DATAPACK));
            }
            return Optional.empty();
        }

        private Optional<ResolvedDefinition<T>> resolveFrom(
                RegistryAccess access, ResourceLocation id, DefinitionSource source) {
            Objects.requireNonNull(access, "access");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(source, "source");
            return switch (source) {
                case DATAPACK -> datapack.get(access, registryKey, id)
                        .map(value -> new ResolvedDefinition<>(id, value, DefinitionSource.DATAPACK));
                case JAVA_API -> Optional.ofNullable(javaApi.get(id))
                        .map(entry -> new ResolvedDefinition<>(id, entry.value, DefinitionSource.JAVA_API));
                case PROVIDER -> {
                    ProviderHit<T> hit = latestProvider(id);
                    yield hit == null ? Optional.empty()
                            : Optional.of(new ResolvedDefinition<>(id, hit.value, DefinitionSource.PROVIDER));
                }
            };
        }

        private Set<ResourceLocation> allIds(RegistryAccess access) {
            Objects.requireNonNull(access, "access");
            lastAccess = access;
            Set<ResourceLocation> datapackIds = datapack.getAllIds(access, registryKey);
            Set<ResourceLocation> result = unionIds(datapackIds);
            if (!javaApi.isEmpty() || !providers.isEmpty()) {
                for (ResourceLocation id : result) {
                    JavaEntry<T> java = javaApi.get(id);
                    ProviderHit<T> hit = latestProvider(id);
                    if (java != null || hit != null) {
                        refreshConflicts(id, java, hit, datapackIds.contains(id));
                    }
                }
            }
            return result;
        }

        private Set<ResourceLocation> allIds(RegistryAccess access, DefinitionSource source) {
            Objects.requireNonNull(access, "access");
            Objects.requireNonNull(source, "source");
            return switch (source) {
                case DATAPACK -> datapack.getAllIds(access, registryKey);
                case JAVA_API -> Set.copyOf(javaApi.keySet());
                case PROVIDER -> {
                    Set<ResourceLocation> ids = new LinkedHashSet<>();
                    for (ProviderEntry<T> provider : providers) {
                        ids.addAll(provider.snapshot.keySet());
                    }
                    yield Collections.unmodifiableSet(ids);
                }
            };
        }

        /**
         * Returns the union of the given datapack id snapshot with the ids
         * contributed by Java API and provider sources.
         */
        private Set<ResourceLocation> unionIds(Set<ResourceLocation> datapackIds) {
            Objects.requireNonNull(datapackIds, "datapackIds");
            if (javaApi.isEmpty() && providers.isEmpty()) {
                return datapackIds;
            }
            Set<ResourceLocation> all = new LinkedHashSet<>(datapackIds);
            all.addAll(javaApi.keySet());
            for (ProviderEntry<T> provider : providers) {
                all.addAll(provider.snapshot.keySet());
            }
            return Collections.unmodifiableSet(all);
        }

        private List<ResolvedDefinition<T>> allResolved(RegistryAccess access) {
            List<ResolvedDefinition<T>> result = new ArrayList<>();
            for (ResourceLocation id : allIds(access)) {
                resolve(access, id).ifPresent(result::add);
            }
            return Collections.unmodifiableList(result);
        }

        // ---- Provider lookup -------------------------------------------

        /**
         * Resolves the winning provider value for one id from the immutable
         * snapshots. Every registered definition provider is snapshotted, so
         * resolution, enumeration and conflict refresh all see the same data;
         * the provider registered last wins.
         */
        private @Nullable ProviderHit<T> latestProvider(ResourceLocation id) {
            T winner = null;
            long winnerSequence = -1;
            long loserSequence = -1;
            int matches = 0;
            for (int i = providers.size() - 1; i >= 0; i--) {
                ProviderEntry<T> provider = providers.get(i);
                T value = provider.snapshot.get(id);
                if (value == null) {
                    continue;
                }
                if (matches == 0) {
                    winner = value;
                    winnerSequence = provider.sequence;
                } else if (matches == 1) {
                    loserSequence = provider.sequence;
                }
                matches++;
            }
            return matches == 0 ? null : new ProviderHit<>(winner, winnerSequence, loserSequence);
        }

        // ---- Conflict reporting ----------------------------------------

        private List<DiagnosticIssue> conflictIssues(
                ResourceLocation id, @Nullable JavaEntry<T> java, @Nullable ProviderHit<T> hit,
                boolean datapackPresent) {
            if (java == null && hit == null) {
                return List.of();
            }
            List<DiagnosticIssue> issues = new ArrayList<>(3);
            if (java != null) {
                if (java.overriddenSequence >= 0) {
                    issues.add(conflict(id, "a later JAVA_API registration overrides an earlier JAVA_API registration; the earlier definition is ignored"));
                }
                if (hit != null) {
                    issues.add(conflict(id, "JAVA_API overrides PROVIDER; the PROVIDER definition is ignored"));
                }
                if (datapackPresent) {
                    issues.add(conflict(id, "JAVA_API overrides DATAPACK; the DATAPACK definition is ignored"));
                }
            } else {
                if (hit.loserSequence >= 0) {
                    issues.add(conflict(id, "a later PROVIDER registration (#" + hit.winnerSequence
                            + ") overrides an earlier PROVIDER registration (#" + hit.loserSequence
                            + "); the earlier definition is ignored"));
                }
                if (datapackPresent) {
                    issues.add(conflict(id, "PROVIDER overrides DATAPACK; the DATAPACK definition is ignored"));
                }
            }
            return issues;
        }

        private DiagnosticIssue conflict(ResourceLocation id, String detail) {
            String message = "Definition source conflict for " + name + " '" + id + "': " + detail + ".";
            return new DiagnosticIssue(DiagnosticIssue.Severity.WARN, name, id, "",
                    DiagnosticIssue.CODE_SOURCE_CONFLICT, message);
        }

        /**
         * Recomputes the conflicts of one id from its already resolved
         * Java API entry, provider hit and datapack presence, then updates
         * the validation report.
         */
        private void refreshConflicts(ResourceLocation id, @Nullable JavaEntry<T> java,
                @Nullable ProviderHit<T> hit, boolean datapackPresent) {
            synchronized (lock) {
                List<DiagnosticIssue> fresh = java == null && hit == null
                        ? List.of()
                        : conflictIssues(id, java, hit, datapackPresent);
                List<DiagnosticIssue> old = conflicts.get(id);
                if (old != null && old.equals(fresh)) {
                    return;
                }
                ValidationReport report = ValidationReport.global();
                if (old != null) {
                    for (DiagnosticIssue issue : old) {
                        report.remove(issue);
                    }
                }
                if (fresh.isEmpty()) {
                    conflicts.remove(id);
                    return;
                }
                List<DiagnosticIssue> copy = List.copyOf(fresh);
                conflicts.put(id, copy);
                for (DiagnosticIssue issue : copy) {
                    if (report.record(issue)) {
                        ModularShoot.LOGGER.warn("{}", issue.format());
                    }
                }
            }
        }

        /**
         * Refreshes the conflicts of one id against the current in-memory
         * state of the Java API and the provider snapshots.
         */
        private void refreshConflictsFor(ResourceLocation id) {
            JavaEntry<T> java = javaApi.get(id);
            ProviderHit<T> hit = latestProvider(id);
            // With neither a Java entry nor a provider snapshot left, the fresh
            // conflict list is empty and any previous issues are withdrawn.
            refreshConflicts(id, java, hit, java == null && hit == null ? false : datapackPresence(id));
        }

        private boolean datapackPresence(ResourceLocation id) {
            RegistryAccess access = lastAccess;
            if (access == null) {
                return false;
            }
            return datapack.get(access, registryKey, id).isPresent();
        }

        /**
         * Recomputes every source conflict of this kind against a freshly
         * applied datapack registry view.
         */
        private void refreshDatapackConflicts(Set<ResourceLocation> datapackIds, RegistryAccess access) {
            Objects.requireNonNull(datapackIds, "datapackIds");
            Objects.requireNonNull(access, "access");
            lastAccess = access;
            synchronized (lock) {
                ValidationReport report = ValidationReport.global();
                for (List<DiagnosticIssue> old : conflicts.values()) {
                    for (DiagnosticIssue issue : old) {
                        report.remove(issue);
                    }
                }
                conflicts.clear();
                if (javaApi.isEmpty() && providers.isEmpty()) {
                    return;
                }
                Set<ResourceLocation> candidates = new LinkedHashSet<>(datapackIds);
                candidates.addAll(javaApi.keySet());
                for (ProviderEntry<T> provider : providers) {
                    candidates.addAll(provider.snapshot.keySet());
                }
                for (ResourceLocation id : candidates) {
                    JavaEntry<T> java = javaApi.get(id);
                    ProviderHit<T> hit = latestProvider(id);
                    if (java != null || hit != null) {
                        refreshConflicts(id, java, hit, datapackIds.contains(id));
                    }
                }
            }
        }


        // ---- Registration ----------------------------------------------

        private RegistrationHandle registerJavaApi(ResourceLocation id, T value) {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(value, "value");
            synchronized (lock) {
                long nextSequence = sequence.incrementAndGet();
                JavaEntry<T> previous = javaApi.get(id);
                JavaEntry<T> entry = new JavaEntry<>(value, nextSequence,
                        previous == null ? -1 : previous.sequence);
                entry.handle = new RegistrationHandle(name, id, DefinitionSource.JAVA_API,
                        () -> unregisterJavaApi(id, entry), null);
                javaApi.put(id, entry);
                RegistrationCoordinator.markJavaApiRegistered(registryKey, id);
                if (previous != null) {
                    previous.handle.deactivate();
                }
                DefinitionGeneration.increment();
                refreshConflictsFor(id);
                return entry.handle;
            }
        }

        private void unregisterJavaApi(ResourceLocation id, JavaEntry<T> entry) {
            synchronized (lock) {
                if (javaApi.get(id) != entry) {
                    return;
                }
                javaApi.remove(id);
                RegistrationCoordinator.releaseJavaApiRegistered(registryKey, id);
                DefinitionGeneration.increment();
                refreshConflictsFor(id);
            }
        }

        private RegistrationHandle registerSnapshotProvider(
                Object origin, Supplier<? extends Map<ResourceLocation, T>> source) {
            Objects.requireNonNull(origin, "provider");
            Objects.requireNonNull(source, "source");
            Map<ResourceLocation, T> snapshot;
            try {
                snapshot = snapshotOf(source.get(), origin);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Definition provider " + origin.getClass().getName()
                        + " for " + name + " failed to supply its initial snapshot", e);
            }
            if (snapshot == null) {
                throw new IllegalArgumentException("Definition provider " + origin.getClass().getName()
                        + " for " + name + " returned a null definition map");
            }
            synchronized (lock) {
                long nextSequence = sequence.incrementAndGet();
                ProviderEntry<T> entry = new ProviderEntry<>(nextSequence, origin, source, snapshot);
                entry.handle = new RegistrationHandle(name, null, DefinitionSource.PROVIDER,
                        () -> unregisterProvider(entry), () -> refreshProvider(entry));
                providers.add(entry);
                DefinitionGeneration.increment();
                for (ResourceLocation id : snapshot.keySet()) {
                    refreshConflictsFor(id);
                }
                return entry.handle;
            }
        }

        private boolean refreshProvider(ProviderEntry<T> entry) {
            synchronized (lock) {
                if (!providers.contains(entry)) {
                    return false;
                }
                Supplier<? extends Map<ResourceLocation, T>> source = entry.source;
                Map<ResourceLocation, T> previous = entry.snapshot;
                Map<ResourceLocation, T> fresh;
                try {
                    fresh = snapshotOf(source.get(), entry.origin);
                } catch (RuntimeException e) {
                    ModularShoot.LOGGER.warn("Definition provider {} for {} threw while refreshing; keeping the previous snapshot.",
                            entry.origin.getClass().getName(), name, e);
                    return false;
                }
                if (fresh == null) {
                    ModularShoot.LOGGER.warn("Definition provider {} for {} returned a null definition map while refreshing; keeping the previous snapshot.",
                            entry.origin.getClass().getName(), name);
                    return false;
                }
                entry.snapshot = fresh;
                DefinitionGeneration.increment();
                Set<ResourceLocation> affected = new LinkedHashSet<>(previous.keySet());
                affected.addAll(fresh.keySet());
                for (ResourceLocation id : affected) {
                    refreshConflictsFor(id);
                }
                return true;
            }
        }

        private void unregisterProvider(ProviderEntry<T> entry) {
            synchronized (lock) {
                if (!providers.remove(entry)) {
                    return;
                }
                DefinitionGeneration.increment();
                for (ResourceLocation id : entry.snapshot.keySet()) {
                    refreshConflictsFor(id);
                }
            }
        }

        private @Nullable Map<ResourceLocation, T> snapshotOf(
                @Nullable Map<ResourceLocation, T> raw, Object origin) {
            if (raw == null) {
                return null;
            }
            Map<ResourceLocation, T> copy = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, T> entry : raw.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    ModularShoot.LOGGER.warn("Definition provider {} for {} returned an entry with a null id or definition; entry ignored.",
                            origin.getClass().getName(), name);
                    continue;
                }
                copy.put(entry.getKey(), entry.getValue());
            }
            return Collections.unmodifiableMap(copy);
        }

        private Map<ResourceLocation, T> javaApiSnapshot() {
            Map<ResourceLocation, T> copy = new LinkedHashMap<>();
            for (Map.Entry<ResourceLocation, JavaEntry<T>> entry : javaApi.entrySet()) {
                copy.put(entry.getKey(), entry.getValue().value);
            }
            return Collections.unmodifiableMap(copy);
        }

        private List<Object> providerOrigins() {
            List<Object> origins = new ArrayList<>(providers.size());
            for (ProviderEntry<T> provider : providers) {
                origins.add(provider.origin);
            }
            return List.copyOf(origins);
        }
    }

    private static final class JavaEntry<T> {
        private final T value;
        private final long sequence;
        private final long overriddenSequence;
        private RegistrationHandle handle;

        private JavaEntry(T value, long sequence, long overriddenSequence) {
            this.value = value;
            this.sequence = sequence;
            this.overriddenSequence = overriddenSequence;
        }
    }

    private static final class ProviderEntry<T> {
        private final long sequence;
        private final Object origin;
        /** Snapshot source re-read by {@link RegistrationHandle#refresh()}. */
        private final Supplier<? extends Map<ResourceLocation, T>> source;
        /** Immutable current snapshot; replaced only by a successful refresh. */
        private volatile Map<ResourceLocation, T> snapshot;
        private RegistrationHandle handle;

        private ProviderEntry(long sequence, Object origin,
                Supplier<? extends Map<ResourceLocation, T>> source,
                Map<ResourceLocation, T> snapshot) {
            this.sequence = sequence;
            this.origin = origin;
            this.source = source;
            this.snapshot = snapshot;
        }
    }

    private record ProviderHit<T>(T value, long winnerSequence, long loserSequence) {
    }

    // ---- Definition kinds ----------------------------------------------

    /** Resolver kind for {@code modularshoot:guns}. */
    public static final Kind<GunDefinition> GUNS =
            new Kind<>("guns", ModularShootRegistries.GUNS_KEY);
    /** Resolver kind for {@code modularshoot:plugins}. */
    public static final Kind<PluginDefinition> PLUGINS =
            new Kind<>("plugins", ModularShootRegistries.PLUGINS_KEY);
    /** Resolver kind for {@code modularshoot:shooters}. */
    public static final Kind<ShooterDefinition> SHOOTERS =
            new Kind<>("shooters", ModularShootRegistries.SHOOTERS_KEY);
    /** Resolver kind for {@code modularshoot:variants}. */
    public static final Kind<VariantDefinition> VARIANTS =
            new Kind<>("variants", ModularShootRegistries.VARIANTS_KEY);
    /** Resolver kind for {@code modularshoot:states}. */
    public static final Kind<StateDefinition> STATES =
            new Kind<>("states", ModularShootRegistries.STATES_KEY);
    /** Resolver kind for {@code modularshoot:plugin_types}. */
    public static final Kind<PluginTypeDefinition> PLUGIN_TYPES =
            new Kind<>("plugin_types", ModularShootRegistries.PLUGIN_TYPES_KEY);

    private static final List<Kind<?>> KINDS =
            List.of(GUNS, PLUGINS, SHOOTERS, VARIANTS, STATES, PLUGIN_TYPES);

    /**
     * Returns every definition kind managed by the resolver.
     *
     * @return an immutable list of kinds
     */
    public static List<Kind<?>> kinds() {
        return KINDS;
    }

    // ---- Static facade: resolution -------------------------------------

    /**
     * Resolves one id across all sources with the precedence
     * {@code JAVA_API > PROVIDER > DATAPACK}.
     *
     * @param access the runtime registry view supplying datapack entries
     * @param kind   the definition kind
     * @param id     the definition id
     * @param <T>    the definition type
     * @return the winning definition with its source, or empty when no source
     *         knows the id
     */
    public static <T> Optional<ResolvedDefinition<T>> resolve(
            RegistryAccess access, Kind<T> kind, ResourceLocation id) {
        return kind.resolve(access, id);
    }

    /**
     * Resolves one id from a single source only.
     *
     * @param access the runtime registry view (used for {@code DATAPACK})
     * @param kind   the definition kind
     * @param id     the definition id
     * @param source the source to read from
     * @param <T>    the definition type
     * @return the definition from that source, or empty when that source does
     *         not define the id
     */
    public static <T> Optional<ResolvedDefinition<T>> resolve(
            RegistryAccess access, Kind<T> kind, ResourceLocation id, DefinitionSource source) {
        return kind.resolveFrom(access, id, source);
    }

    /**
     * Resolves the winning value of one id.
     *
     * @param access the runtime registry view
     * @param kind   the definition kind
     * @param id     the definition id
     * @param <T>    the definition type
     * @return the winning value, or empty when no source knows the id
     */
    public static <T> Optional<T> get(RegistryAccess access, Kind<T> kind, ResourceLocation id) {
        return kind.resolve(access, id).map(ResolvedDefinition::value);
    }

    /**
     * Resolves the value of one id from a single source only.
     *
     * @param access the runtime registry view
     * @param kind   the definition kind
     * @param id     the definition id
     * @param source the source to read from
     * @param <T>    the definition type
     * @return the value from that source, or empty
     */
    public static <T> Optional<T> get(
            RegistryAccess access, Kind<T> kind, ResourceLocation id, DefinitionSource source) {
        return kind.resolveFrom(access, id, source).map(ResolvedDefinition::value);
    }

    /**
     * Returns every id of a kind across all sources.
     *
     * @param access the runtime registry view
     * @param kind   the definition kind
     * @param <T>    the definition type
     * @return an unmodifiable set with the union of datapack, Java API and
     *         provider ids
     */
    public static <T> Set<ResourceLocation> getAllIds(RegistryAccess access, Kind<T> kind) {
        return kind.allIds(access);
    }

    /**
     * Returns the ids of a kind contributed by one source only.
     *
     * @param access the runtime registry view (used for {@code DATAPACK})
     * @param kind   the definition kind
     * @param source the source to enumerate
     * @param <T>    the definition type
     * @return an unmodifiable set of ids from that source
     */
    public static <T> Set<ResourceLocation> getAllIds(
            RegistryAccess access, Kind<T> kind, DefinitionSource source) {
        return kind.allIds(access, source);
    }

    /**
     * Returns the union of an already collected datapack id snapshot with the
     * ids contributed by Java API and provider sources.
     *
     * <p>Used by reload validation, which already holds the memoised datapack
     * id set and must not traverse the registry again.</p>
     *
     * @param kind        the definition kind
     * @param datapackIds the datapack ids collected for this kind
     * @param <T>         the definition type
     * @return an unmodifiable set of all ids
     */
    public static <T> Set<ResourceLocation> getAllIds(Kind<T> kind, Set<ResourceLocation> datapackIds) {
        return kind.unionIds(datapackIds);
    }

    /**
     * Resolves every id of a kind with its source.
     *
     * @param access the runtime registry view
     * @param kind   the definition kind
     * @param <T>    the definition type
     * @return an immutable list of every resolved definition
     */
    public static <T> List<ResolvedDefinition<T>> getAll(RegistryAccess access, Kind<T> kind) {
        return kind.allResolved(access);
    }

    // ---- Static facade: registration -----------------------------------

    /**
     * Registers a Java API definition and returns its handle.
     *
     * @param kind  the definition kind
     * @param id    the definition id
     * @param value the definition value
     * @param <T>   the definition type
     * @return the registration handle
     */
    public static <T> RegistrationHandle registerJavaApi(Kind<T> kind, ResourceLocation id, T value) {
        Objects.requireNonNull(kind, "kind");
        return kind.registerJavaApi(id, value);
    }

    /**
     * Registers a snapshot provider: the supplied map is copied now, so later
     * changes to the provider's own state are not observed until
     * {@link RegistrationHandle#refresh()} re-reads it.
     *
     * @param kind   the definition kind
     * @param origin the provider object, kept for introspection
     * @param source supplies the provider's current definitions; invoked once
     *               now and again on every {@link RegistrationHandle#refresh()}
     * @param <T>    the definition type
     * @return the registration handle
     */
    public static <T> RegistrationHandle registerProvider(
            Kind<T> kind, Object origin, Supplier<? extends Map<ResourceLocation, T>> source) {
        Objects.requireNonNull(kind, "kind");
        return kind.registerSnapshotProvider(origin, source);
    }

    /**
     * Returns a snapshot of the Java API definitions of one kind.
     *
     * @param kind the definition kind
     * @param <T>  the definition type
     * @return an unmodifiable map of id to Java API definition
     */
    public static <T> Map<ResourceLocation, T> getJavaApiDefinitions(Kind<T> kind) {
        Objects.requireNonNull(kind, "kind");
        return kind.javaApiSnapshot();
    }

    /**
     * Returns whether the Java API defines the given id.
     *
     * @param kind the definition kind
     * @param id   the definition id
     * @return {@code true} when a Java API definition is registered
     */
    public static boolean isJavaApiRegistered(Kind<?> kind, ResourceLocation id) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
        return kind.javaApi.containsKey(id);
    }

    /**
     * Returns the provider objects registered for a kind, in registration
     * order.
     *
     * @param kind the definition kind
     * @return an immutable list of the registered provider objects
     */
    public static List<Object> getProviderOrigins(Kind<?> kind) {
        Objects.requireNonNull(kind, "kind");
        return kind.providerOrigins();
    }

    // ---- Static facade: reload integration -----------------------------

    /**
     * Recomputes every source conflict of a kind against the datapack ids of
     * a freshly applied reload. Called once per kind by the reload listener.
     *
     * @param kind        the definition kind
     * @param datapackIds the ids present in the reloaded datapack registry
     * @param access      the reloaded registry view
     * @param <T>         the definition type
     */
    public static <T> void refreshDatapackConflicts(
            Kind<T> kind, Set<ResourceLocation> datapackIds, RegistryAccess access) {
        Objects.requireNonNull(kind, "kind");
        kind.refreshDatapackConflicts(datapackIds, access);
    }
}
