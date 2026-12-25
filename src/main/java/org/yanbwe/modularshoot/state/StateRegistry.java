package org.yanbwe.modularshoot.state;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;

/**
 * Read-only query API for the {@code modularshoot:states} definition space,
 * backed by {@link DefinitionResolver}.
 *
 * <p>The datapack source is the dynamic registry registered via NeoForge's
 * {@code DataPackRegistryEvent} (see {@link org.yanbwe.modularshoot.registry.ModularShootRegistries#STATES_KEY}).
 * It is populated from datapack JSONs at
 * {@code data/<namespace>/modularshoot/states/<state_id>.json} when a world is
 * loaded and synced to clients on connect; the datapack source is
 * <strong>empty on the main menu</strong>. Java API and
 * provider definitions live in the resolver and are merged with the datapack
 * source by {@code JAVA_API > PROVIDER > DATAPACK} precedence (the later
 * registration wins within one source). Every query method takes a
 * {@link RegistryAccess} (or a {@link Level} that provides one) so the caller
 * supplies the correct runtime view for the datapack source.</p>
 *
 * <p>The framework pre-registers <strong>zero</strong> states. The
 * {@code modularshoot:ammo_damage_type} id is only a convention; upper-layer mods register it themselves when they
 * need it. This class exposes read access only; definitions from every source
 * are merged by the resolver.</p>
 *
 * <p>Registry contents are hot-reloadable via {@code /reload}. All methods are
 * static utility methods; the class is not instantiable.</p>
 */
public final class StateRegistry {
    private StateRegistry() {
    }

    /** Resolver kind backing every state query and enumeration of this class. */
    private static final DefinitionResolver.Kind<StateDefinition> KIND = DefinitionResolver.STATES;

    /**
     * Looks up a state definition by id in the {@code modularshoot:states}
     * registry.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param stateId        the state definition id, e.g.
     *                       {@code examplemod:kill_count}
     * @return the matching {@link StateDefinition}, or {@code Optional.empty()}
     *         when the registry is absent or the id is not registered
     */
    public static Optional<StateDefinition> getState(RegistryAccess registryAccess, ResourceLocation stateId) {
        return DefinitionResolver.get(registryAccess, KIND, stateId);
    }

    /**
     * Looks up a state definition together with the source that supplied it.
     *
     * @param registryAccess the runtime registry view
     * @param stateId        the state definition id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<StateDefinition>> getStateDefinition(
            RegistryAccess registryAccess, ResourceLocation stateId) {
        return DefinitionResolver.resolve(registryAccess, KIND, stateId);
    }

    /**
     * Convenience overload that derives the registry view from a {@link Level}.
     *
     * @param level   the world providing the {@link RegistryAccess}
     * @param stateId the state definition id
     * @return the matching {@link StateDefinition}, or {@code Optional.empty()}
     *         when the id is not registered
     */
    public static Optional<StateDefinition> getState(Level level, ResourceLocation stateId) {
        return getState(level.registryAccess(), stateId);
    }

    /**
     * Returns a stream of every resolved state definition, including
     * datapack, Java API and snapshot provider entries.
     *
     * @param registryAccess the runtime registry view
     * @return a stream of all winning {@link StateDefinition} values; empty
     *         when no source defines any state
     */
    public static Stream<StateDefinition> getAllStates(RegistryAccess registryAccess) {
        return DefinitionResolver.getAll(registryAccess, KIND).stream()
                .map(ResolvedDefinition::value);
    }

    /**
     * Returns every known state id: the union of datapack, Java API and
     * provider ids.
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all state ids
     */
    public static Set<ResourceLocation> getAllStateIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the state ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllStateIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }

    /**
     * Checks whether a state definition is registered under the given id.
     *
     * @param registryAccess the runtime registry view
     * @param stateId        the state definition id to test
     * @return {@code true} if the id is registered; {@code false} when the
     *         registry is absent or the id is not registered
     */
    public static boolean isRegistered(RegistryAccess registryAccess, ResourceLocation stateId) {
        return DefinitionResolver.get(registryAccess, KIND, stateId).isPresent();
    }
}
