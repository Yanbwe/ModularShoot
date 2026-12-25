package org.yanbwe.modularshoot.plugin;

import java.util.Optional;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;

/**
 * Read-only query API for the {@code modularshoot:plugin_types} definition
 * space, backed by {@link DefinitionResolver}.
 *
 * <p>The datapack source is the dynamic registry registered via NeoForge's
 * {@code DataPackRegistryEvent} (see {@link org.yanbwe.modularshoot.registry.ModularShootRegistries#PLUGIN_TYPES_KEY}).
 * It is populated automatically from datapack JSONs located at
 * {@code data/<namespace>/modularshoot/plugin_types/<id>.json} when a world is
 * loaded and synced to clients on connect; the datapack source is
 * <strong>empty on the main menu</strong>. Java API and
 * provider definitions live in the resolver and are merged with the datapack
 * source by {@code JAVA_API > PROVIDER > DATAPACK} precedence (the later
 * registration wins within one source). Every query method takes a
 * {@link RegistryAccess} (or a {@link Level} that provides one) so the caller
 * supplies the correct runtime view for the datapack source.</p>
 *
 * <p>This class exposes read access only; definitions from every source are
 * merged by the resolver.</p>
 *
 * <p><strong>Note on empty tags:</strong> a plugin type registered with an
 * empty {@code tags} list cannot match any plugin and a {@code WARN} is logged
 * at registration time. This validation is outside the
 * Codec's responsibility and is enforced by the registration layer, not by
 * this query API.</p>
 *
 * <p>All methods are static utility methods; the class is not instantiable.</p>
 */
public final class PluginTypeRegistry {
    private PluginTypeRegistry() {
    }

    /** Resolver kind backing every plugin type query and enumeration of this class. */
    private static final DefinitionResolver.Kind<PluginTypeDefinition> KIND = DefinitionResolver.PLUGIN_TYPES;

    /**
     * Looks up a plugin type definition by id in the
     * {@code modularshoot:plugin_types} registry.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param pluginTypeId   the plugin type id, e.g.
     *                       {@code modularshoot:barrel}
     * @return the matching {@link PluginTypeDefinition}, or
     *         {@code Optional.empty()} when the registry is absent or the id is
     *         not registered
     */
    public static Optional<PluginTypeDefinition> getPluginType(RegistryAccess registryAccess, ResourceLocation pluginTypeId) {
        return DefinitionResolver.get(registryAccess, KIND, pluginTypeId);
    }

    /**
     * Looks up a plugin type definition together with the source that
     * supplied it.
     *
     * @param registryAccess the runtime registry view
     * @param pluginTypeId   the plugin type id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<PluginTypeDefinition>> getPluginTypeDefinition(
            RegistryAccess registryAccess, ResourceLocation pluginTypeId) {
        return DefinitionResolver.resolve(registryAccess, KIND, pluginTypeId);
    }

    /**
     * Convenience overload that derives the registry view from a {@link Level}.
     *
     * @param level        the world providing the {@link RegistryAccess}
     * @param pluginTypeId the plugin type id
     * @return the matching {@link PluginTypeDefinition}, or
     *         {@code Optional.empty()} when the id is not registered
     */
    public static Optional<PluginTypeDefinition> getPluginType(Level level, ResourceLocation pluginTypeId) {
        return getPluginType(level.registryAccess(), pluginTypeId);
    }

    /**
     * Returns every registered plugin type id in the
     * {@code modularshoot:plugin_types} registry.
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all plugin type ids; an empty set when the
     *         registry is absent (e.g. on the main menu)
     */
    public static Set<ResourceLocation> getAllPluginTypeIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the plugin type ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllPluginTypeIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }
}
