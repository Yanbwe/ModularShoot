package org.yanbwe.modularshoot.plugin;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

/**
 * Source of plugin definitions contributed through the {@code PROVIDER}
 * channel of {@link org.yanbwe.modularshoot.registry.DefinitionResolver}
 * (mirrors the gun-side
 * {@link org.yanbwe.modularshoot.registry.gun.GunDefinitionProvider}).
 *
 * <p>{@link #getDefinitions()} is the single abstract contract. A provider
 * supplies every definition it owns as one enumerable snapshot. The map is
 * copied when the provider is registered through
 * {@link PluginRegistry#registerPluginDefinitionProvider}; the returned
 * {@code RegistrationHandle.refresh()} re-reads it. Providers are enumerable
 * (creative tabs, commands, binding validation, tooltips), take part in
 * conflict reporting and advance the definition generation on registration,
 * successful refresh and unregistration.</p>
 *
 * <p>There is no query-time definition provider mode. Per-player or otherwise
 * dynamic attribute values belong to
 * {@link org.yanbwe.modularshoot.attribute.PlayerAttributeSourceProvider}.</p>
 *
 * <p>Precedence is {@code JAVA_API > PROVIDER > DATAPACK}. Within the
 * provider source the provider registered last wins. An override by another
 * source or provider is recorded as a {@code WARN} conflict in the
 * validation report.</p>
 *
 * <p>Implementations must be side-safe (no client-only calls) because
 * {@code getPlugin} runs on both sides. Definitions should be deterministic
 * across ends: client query points (tooltip, item name resolution,
 * rendering) have no access to server-side player state, and the framework
 * has no sync mechanism for provider results.</p>
 *
 * <p>Registration is process-wide and survives {@code /reload}; use
 * {@link PluginRegistry#registerPluginDefinitionProvider} (or the
 * {@code ModularShootAPI} facade).</p>
 */
@FunctionalInterface
public interface PluginDefinitionProvider {

    /**
     * Returns every definition this provider contributes as one snapshot.
     *
     * <p>The map is read once at registration and again on every handle
     * {@code refresh()}. A {@code null} map is rejected at registration (or
     * ignored while refreshing, keeping the previous snapshot); entries with
     * a {@code null} id or definition are ignored with a warning.</p>
     *
     * @return a snapshot of id to definition; must not be {@code null}
     */
    @NotNull Map<ResourceLocation, PluginDefinition> getDefinitions();

    /**
     * Resolves a plugin definition from this provider's current snapshot.
     *
     * <p>Convenience view over {@code getDefinitions().get(pluginId)}; the
     * registry never asks this method independently of the snapshot.</p>
     *
     * @param pluginId the plugin definition id being looked up
     * @return the definition, or empty when this provider does not supply it
     */
    default @NotNull Optional<PluginDefinition> get(@NotNull ResourceLocation pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return Optional.ofNullable(getDefinitions().get(pluginId));
    }
}
