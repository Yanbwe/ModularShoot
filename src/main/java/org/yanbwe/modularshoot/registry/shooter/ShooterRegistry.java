package org.yanbwe.modularshoot.registry.shooter;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;

/**
 * Query and registration API for the {@code modularshoot:shooters}
 * definition space, backed by {@link DefinitionResolver}.
 *
 * <p>The datapack source is the dynamic registry registered via NeoForge's
 * {@code DataPackRegistryEvent} (see {@link ModularShootRegistries#SHOOTERS_KEY}).
 * It is populated from {@code data/<namespace>/modularshoot/shooters/<id>.json}
 * when a world is loaded and synced to clients on connect; it is
 * <strong>empty on the main menu</strong>. Every query
 * method therefore takes a {@link RegistryAccess} (or a {@link Level} that
 * provides one) so the caller supplies the correct runtime view.</p>
 *
 * <p>Three sources contribute shooter definitions, resolved with precedence
 * {@code JAVA_API > PROVIDER > DATAPACK}; within one source the later
 * registration wins. Every override is recorded as a {@code WARN} conflict
 * in {@link org.yanbwe.modularshoot.datapack.ValidationReport#global()}.
 * Java API registrations use {@link #registerShooter} and survive
 * {@code /reload}; the resolver's provider channel is available for
 * programmatic providers. Each mutation advances
 * {@link org.yanbwe.modularshoot.registry.DefinitionGeneration}.</p>
 *
 * <p>All methods are static utility methods; the class is not instantiable.</p>
 */
public final class ShooterRegistry {

    /** Resolver kind backing every shooter query and enumeration of this class. */
    private static final DefinitionResolver.Kind<ShooterDefinition> KIND = DefinitionResolver.SHOOTERS;

    private ShooterRegistry() {
    }

    // ---- Java API registration ------------------------------------------

    /**
     * Registers a shooter definition via the Java API.
     *
     * <p>Must be called during mod initialisation (before datapack loading
     * begins, i.e. in the mod constructor or
     * {@code FMLCommonSetupEvent}). Registration marks the id with
     * {@link RegistrationCoordinator#markJavaApiRegistered}; the claim is
     * released when the final handle for the id is unregistered. The
     * definition takes priority over provider and datapack entries with the
     * same id and every override is reported as a {@code WARN} conflict.</p>
     *
     * <p>Java-API-registered entries are kept in the resolver and survive
     * {@code /reload} because they are not part of the per-world datapack
     * registry instance. Re-registering the same id replaces the previous
     * definition: the earlier handle becomes inactive and the generation
     * advances.</p>
     *
     * @param shooterId  the shooter definition id, e.g.
     *                   {@code modularshoot:bone_shooter}; must not be
     *                   {@code null}
     * @param definition the shooter definition; must not be {@code null}
     * @return a registration handle; {@code unregister()} removes the
     *         definition and advances the generation, repeated calls are
     *         no-ops
     */
    public static RegistrationHandle registerShooter(ResourceLocation shooterId, ShooterDefinition definition) {
        Objects.requireNonNull(shooterId, "shooterId");
        Objects.requireNonNull(definition, "definition");
        return DefinitionResolver.registerJavaApi(KIND, shooterId, definition);
    }

    /**
     * Returns an unmodifiable snapshot of all shooter definitions registered
     * via the Java API.
     *
     * <p>This is a read-only view of the Java API source; it does
     * <strong>not</strong> include provider or datapack entries.</p>
     *
     * @return an unmodifiable map of Java-API-registered shooter ids to
     *         definitions; empty when no shooters have been registered via
     *         the Java API
     */
    public static Map<ResourceLocation, ShooterDefinition> getJavaApiRegisteredShooters() {
        return DefinitionResolver.getJavaApiDefinitions(KIND);
    }

    // ---- Query methods --------------------------------------------------

    /**
     * Looks up a shooter definition by id in the
     * {@code modularshoot:shooters} definition space.
     *
     * <p>Resolution order is {@code JAVA_API > PROVIDER > DATAPACK}; within
     * the provider source the provider registered last wins. A provider
     * definition overrides a datapack entry with the same id and the override
     * is recorded as a {@code WARN} conflict.</p>
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param shooterId      the shooter definition id, e.g.
     *                       {@code modularshoot:bone_shooter}
     * @return the matching {@link ShooterDefinition}, or
     *         {@code Optional.empty()} when no source knows the id
     */
    public static Optional<ShooterDefinition> getShooter(
            RegistryAccess registryAccess, ResourceLocation shooterId) {
        return DefinitionResolver.get(registryAccess, KIND, shooterId);
    }

    /**
     * Looks up a shooter definition together with the source that supplied it.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param shooterId      the shooter definition id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<ShooterDefinition>> getShooterDefinition(
            RegistryAccess registryAccess, ResourceLocation shooterId) {
        return DefinitionResolver.resolve(registryAccess, KIND, shooterId);
    }

    /**
     * Convenience overload that derives the registry view from a {@link Level}.
     *
     * @param level     the world providing the {@link RegistryAccess}
     * @param shooterId the shooter definition id
     * @return the matching {@link ShooterDefinition}, or
     *         {@code Optional.empty()} when the id is not registered
     */
    public static Optional<ShooterDefinition> getShooter(Level level, ResourceLocation shooterId) {
        return getShooter(level.registryAccess(), shooterId);
    }

    /**
     * Returns every known shooter id: the union of datapack, Java API and
     * provider ids. When the same id appears in several sources it is
     * included once.
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all shooter ids; an empty set when the
     *         registry is absent and no other source knows any id
     */
    public static Set<ResourceLocation> getAllShooterIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the shooter ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllShooterIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }
}
