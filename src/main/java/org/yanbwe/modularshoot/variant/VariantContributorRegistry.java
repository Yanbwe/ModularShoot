package org.yanbwe.modularshoot.variant;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;

/**
 * Registry and collection hub for {@link VariantContributor}s.
 *
 * <p>Provides the extension point where third-party mods (e.g. trinkets)
 * register weight modifiers for the per-shot variant pool. The
 * framework itself registers zero contributors by default.</p>
 *
 * <p>The contributor list is a {@link CopyOnWriteArrayList} so that registration
 * from mod init threads and iteration from the server shoot path do not
 * require external synchronisation. Registration happens rarely (during mod
 * init) while {@link #collect()} runs on every shot; the copy-on-write cost is
 * therefore paid on the rare path and iteration is lock-free.</p>
 *
 * <p>All methods are static; the class is not instantiable.</p>
 */
public final class VariantContributorRegistry {

    /**
     * Thread-safe list of contributors registered by third-party mods.
     */
    private static final List<VariantContributor> CONTRIBUTORS = new CopyOnWriteArrayList<>();

    /**
     * Monotonic contributor-set version: incremented on every register/clear.
     * Observability signal only — {@link VariantPoolService} assembles the pool
     * anew on every shot (contributors may depend on per-player/per-time state),
     * so no cache consumes this version; it remains as an easy change detector.
     */
    private static final AtomicLong VERSION = new AtomicLong();

    private VariantContributorRegistry() {
    }

    /**
     * Returns the current contributor-set version.
     *
     * <p>Increments on {@link #register} and {@link #clear} (test isolation),
     * so a change is always observable without iterating the contributors.</p>
     *
     * @return a non-negative monotonically increasing version
     */
    public static long version() {
        return VERSION.get();
    }

    /**
     * Registers a variant weight contributor.
     *
     * <p>Registered contributors are queried by {@link #collect()} every time
     * a shot's variant pool is assembled. Contributors run in registration
     * order; same-variant modifiers are merged in that order, earlier
     * contributors first.</p>
     *
     * <p>Safe to call during mod common-setup; the underlying list is
     * thread-safe.</p>
     *
     * @param contributor the contributor to register; must not be {@code null}
     */
    public static org.yanbwe.modularshoot.registry.RegistrationHandle register(VariantContributor contributor) {
        Objects.requireNonNull(contributor, "contributor");
        CONTRIBUTORS.add(contributor);
        VERSION.incrementAndGet();
        return org.yanbwe.modularshoot.registry.RegistrationHandle.of("variant_contributors", null, () -> {
            if (CONTRIBUTORS.remove(contributor)) { VERSION.incrementAndGet(); }
        });
    }

    /**
     * Collects every registered contributor's weight modifiers into a
     * per-shot map.
     *
     * <p>Contributors run in registration order; each declared
     * "variant id &rarr; modifier" pair is appended to that id's list, so a
     * variant declared by several contributors ends up with all its modifiers
     * in registration order (先注册的在前). The returned map preserves
     * first-declaration order of the variant ids and, together with every
     * value list, is an unmodifiable snapshot: later contributor changes are
     * not reflected in a previously returned map.</p>
     *
     * @return an unmodifiable map of variant id &rarr; unmodifiable weight
     *         modifier lists; never {@code null}, empty when no contributors
     *         are registered
     */
    public static Map<ResourceLocation, List<AttributeModifier>> collect() {
        Map<ResourceLocation, List<AttributeModifier>> out = new LinkedHashMap<>();
        for (VariantContributor contributor : CONTRIBUTORS) {
            ExtensionInvoker.run("variant_contributor:" + contributor.getClass().getName(),
                    () -> contributor.contribute((id, modifier) -> {
                        if (id == null || modifier == null) {
                            return;
                        }
                        out.computeIfAbsent(id, key -> new ArrayList<>()).add(modifier);
                    }));
        }
        Map<ResourceLocation, List<AttributeModifier>> snapshot = new LinkedHashMap<>();
        out.forEach((id, modifiers) -> snapshot.put(id, List.copyOf(modifiers)));
        return Collections.unmodifiableMap(snapshot);
    }

    /**
     * Clears all registered contributors (test isolation only; not part of the
     * public extension contract).
     */
    static void clear() {
        CONTRIBUTORS.clear();
        VERSION.incrementAndGet();
    }
}
