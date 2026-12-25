package org.yanbwe.modularshoot.registry.variant;

import java.util.Optional;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;

/**
 * Query API for the {@code modularshoot:variants} definition space, backed by
 * {@link DefinitionResolver}.
 *
 * <p>The datapack source is populated from datapack JSONs at
 * {@code data/<namespace>/modularshoot/variants/<id>.json} when a world is
 * loaded and synced to clients on connect (see
 * {@link org.yanbwe.modularshoot.registry.ModularShootRegistries#VARIANTS_KEY}); the datapack source is empty on
 * the main menu. The resolver merges it with provider-supplied variant
 * definitions by {@code JAVA_API > PROVIDER > DATAPACK} precedence (the later
 * registration wins within one source). Every query takes a
 * {@link RegistryAccess} so the caller supplies the correct runtime view for
 * the datapack source.</p>
 *
 * <p>This class intentionally provides <strong>read access only</strong>:
 * no Java API registration method is exposed here.</p>
 *
 * <p>All methods are static utility methods; the class is not instantiable.</p>
 */
public final class VariantRegistry {
    private VariantRegistry() {
    }

    /** Resolver kind backing every variant query and enumeration of this class. */
    private static final DefinitionResolver.Kind<VariantDefinition> KIND = DefinitionResolver.VARIANTS;

    /**
     * Looks up a variant definition by id in the {@code modularshoot:variants}
     * registry.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param variantId      the variant definition id, e.g.
     *                       {@code modularshoot:heavy}
     * @return the matching {@link VariantDefinition}, or
     *         {@code Optional.empty()} when the registry is absent or the id
     *         is not registered
     */
    public static Optional<VariantDefinition> getVariant(RegistryAccess registryAccess, ResourceLocation variantId) {
        return DefinitionResolver.get(registryAccess, KIND, variantId);
    }

    /**
     * Looks up a variant definition together with the source that supplied it.
     *
     * @param registryAccess the runtime registry view
     * @param variantId      the variant definition id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<VariantDefinition>> getVariantDefinition(
            RegistryAccess registryAccess, ResourceLocation variantId) {
        return DefinitionResolver.resolve(registryAccess, KIND, variantId);
    }

    /**
     * Returns every known variant id: the union of datapack, Java API and
     * provider ids.
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all variant ids
     */
    public static Set<ResourceLocation> getAllVariantIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the variant ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllVariantIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }
}
