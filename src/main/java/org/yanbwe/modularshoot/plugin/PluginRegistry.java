package org.yanbwe.modularshoot.plugin;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;

/**
 * Query and factory API for the {@code modularshoot:plugins} definition
 * space, backed by {@link DefinitionResolver}.
 *
 * <p>The datapack source is the dynamic registry registered via NeoForge's
 * {@code DataPackRegistryEvent} (see {@link ModularShootRegistries#PLUGINS_KEY}).
 * It is populated from {@code data/<namespace>/modularshoot/plugins/<id>.json}
 * when a world is loaded and synced to clients on connect; it is
 * <strong>empty on the main menu</strong>. Every query
 * method therefore takes a {@link RegistryAccess} (or a {@link Level} that
 * provides one) so the caller supplies the correct runtime view.</p>
 *
 * <p>Three sources contribute plugin definitions, resolved with precedence
 * {@code JAVA_API > PROVIDER > DATAPACK}; within one source the later
 * registration wins. Every override is recorded as a {@code WARN} conflict
 * in {@link org.yanbwe.modularshoot.datapack.ValidationReport#global()}.
 * Java API registrations use {@link #registerPlugin}, providers use
 * {@link #registerPluginDefinitionProvider}: every provider supplies an
 * enumerable snapshot through
 * {@link PluginDefinitionProvider#getDefinitions()}, copied at registration
 * and re-read only on refresh. There is no query-time definition provider
 * mode. Each mutation advances
 * {@link org.yanbwe.modularshoot.registry.DefinitionGeneration}.</p>
 *
 * <p><strong>Note on empty tags:</strong> a plugin registered with an empty
 * {@code tags} list cannot match any category and therefore cannot be
 * installed on any gun; the registry loader emits a {@code WARN} for such
 * entries at registration time. This validation is
 * outside the Codec's responsibility and is enforced by the registration
 * layer, not by this query API.</p>
 *
 * <p>The {@link #createPluginStack(ResourceLocation)} factory method does
 * <strong>not</strong> query the registry, so it is safe to call before a
 * world is loaded (e.g. for creative tabs).</p>
 *
 * <p>All methods are static utility methods; the class is not instantiable.</p>
 */
public final class PluginRegistry {

    /** Resolver kind backing every plugin query and enumeration of this class. */
    private static final DefinitionResolver.Kind<PluginDefinition> KIND = DefinitionResolver.PLUGINS;

    private PluginRegistry() {
    }

    // ---- Java API registration -----------------------------------------

    /**
     * Registers a plugin definition via the Java API.
     *
     * <p>Must be called during mod initialisation (before datapack loading
     * begins). Registration marks the id with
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
     * @param pluginId   the plugin definition id, e.g.
     *                   {@code mypack:rapid_affix}; must not be {@code null}
     * @param definition the plugin definition; must not be {@code null}
     * @return a registration handle; {@code unregister()} removes the
     *         definition and advances the generation, repeated calls are
     *         no-ops
     */
    public static RegistrationHandle registerPlugin(ResourceLocation pluginId, PluginDefinition definition) {
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(definition, "definition");
        RegistrationHandle handle = DefinitionResolver.registerJavaApi(KIND, pluginId, definition);
        RegistrationCoordinator.markJavaApiRegistered(ModularShootRegistries.PLUGINS_KEY, pluginId);
        return handle;
    }

    /**
     * Registers a plugin definition provider.
     *
     * <p>{@link PluginDefinitionProvider#getDefinitions()} is the sole
     * provider contract: its definitions are copied now and re-read only by
     * {@code RegistrationHandle.refresh()}. Providers are enumerable, part of
     * the {@code PROVIDER} source and take part in conflict reporting;
     * Java-API definitions always win, and among providers the one registered
     * last wins. Registration is process-wide and survives {@code /reload}.
     * There is no query-time definition provider mode.</p>
     *
     * @param provider the provider to register; must not be {@code null}
     * @return a registration handle; {@code unregister()} removes the
     *         provider and advances the generation, {@code refresh()}
     *         re-reads the provider's snapshot
     */
    public static RegistrationHandle registerPluginDefinitionProvider(PluginDefinitionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return DefinitionResolver.registerProvider(KIND, provider, provider::getDefinitions);
    }

    /**
     * Returns an unmodifiable snapshot of all registered plugin definition
     * providers, in registration order (read-only view for testing and
     * debugging).
     *
     * @return an unmodifiable list of the registered providers; empty when
     *         none have been registered
     */
    public static List<PluginDefinitionProvider> getPluginDefinitionProviders() {
        return DefinitionResolver.getProviderOrigins(KIND).stream()
                .filter(PluginDefinitionProvider.class::isInstance)
                .map(PluginDefinitionProvider.class::cast)
                .toList();
    }

    /**
     * Returns an unmodifiable snapshot of all plugin definitions registered
     * via the Java API (does <strong>not</strong> include provider or
     * datapack entries).
     *
     * @return an unmodifiable map of Java-API-registered plugin ids to
     *         definitions
     */
    public static Map<ResourceLocation, PluginDefinition> getJavaApiRegisteredPlugins() {
        return DefinitionResolver.getJavaApiDefinitions(KIND);
    }

    // ---- Query methods --------------------------------------------------

    /**
     * Looks up a plugin definition by id in the {@code modularshoot:plugins}
     * definition space.
     *
     * <p>Resolution order is {@code JAVA_API > PROVIDER > DATAPACK}; within
     * the provider source the provider registered last wins. A provider
     * definition overrides a datapack entry with the same id and the override
     * is recorded as a {@code WARN} conflict; it is never silently shadowed
     * by the datapack entry.</p>
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param pluginId       the plugin definition id, e.g.
     *                       {@code modularshoot:rapid_barrel}
     * @return the matching {@link PluginDefinition}, or
     *         {@code Optional.empty()} when no source knows the id
     */
    public static Optional<PluginDefinition> getPlugin(RegistryAccess registryAccess, ResourceLocation pluginId) {
        return DefinitionResolver.get(registryAccess, KIND, pluginId);
    }

    /**
     * Looks up a plugin definition together with the source that supplied it.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param pluginId       the plugin definition id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<PluginDefinition>> getPluginDefinition(
            RegistryAccess registryAccess, ResourceLocation pluginId) {
        return DefinitionResolver.resolve(registryAccess, KIND, pluginId);
    }

    /**
     * Looks up a plugin definition from one source only.
     *
     * @param registryAccess the runtime registry view
     * @param pluginId       the plugin definition id
     * @param source         the source to read from
     * @return the definition supplied by that source, or empty
     */
    public static Optional<PluginDefinition> getPlugin(
            RegistryAccess registryAccess, ResourceLocation pluginId, DefinitionSource source) {
        return DefinitionResolver.get(registryAccess, KIND, pluginId, source);
    }

    /**
     * Convenience overload that derives the registry view from a {@link Level}.
     *
     * @param level    the world providing the {@link RegistryAccess}
     * @param pluginId the plugin definition id
     * @return the matching {@link PluginDefinition}, or
     *         {@code Optional.empty()} when the id is not registered
     */
    public static Optional<PluginDefinition> getPlugin(Level level, ResourceLocation pluginId) {
        return getPlugin(level.registryAccess(), pluginId);
    }

    /**
     * Returns every known plugin id: the union of datapack, Java API and
     * provider ids. When the same id appears in several sources it is
     * included once.
     *
     * <p>Every registered provider contributes the ids of its current
     * snapshot; there is no query-time provider mode. Use
     * {@link #getAllPluginIds(RegistryAccess, DefinitionSource)} with
     * {@link DefinitionSource#PROVIDER} to enumerate only provider ids.</p>
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all plugin ids; an empty set when the
     *         registry is absent and no other source knows any id
     */
    public static Set<ResourceLocation> getAllPluginIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the plugin ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllPluginIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }

    /**
     * Creates a plugin {@link ItemStack} for the given plugin id.
     *
     * <p>The stack is backed by the framework {@code modularshoot:plugin} item
     * and carries a {@link PluginData} component identifying the plugin
     * definition. No registry lookup is performed, so this is safe to call
     * before a world is loaded (e.g. for creative tabs).</p>
     *
     * @param pluginId the plugin definition id to bind to the stack
     * @return a new {@link ItemStack} with {@code plugin_data} set
     */
    public static ItemStack createPluginStack(ResourceLocation pluginId) {
        ItemStack stack = new ItemStack(ModularShootItems.PLUGIN_ITEM.get());
        stack.set(ModularShootDataComponents.PLUGIN_DATA.get(), new PluginData(pluginId));
        return stack;
    }
}
