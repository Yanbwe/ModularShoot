package org.yanbwe.modularshoot.datapack;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import org.yanbwe.modularshoot.degradation.AttributeBindsDegradationHandler;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.state.StateDefinition;

/**
 * Post-reload cross-reference validator for the framework datapack tables.
 *
 * <p>Each framework table can reference other tables (a gun's {@code stats}
 * keys reference {@code attribute_meta} entries) and vanilla registries (a
 * plugin's {@code modifiers.attribute} references the vanilla
 * {@code ATTRIBUTE} registry). A typo in such an id registered fine before:
 * the entry was accepted but the reference silently resolved to nothing at
 * runtime — zero feedback to the datapack author. This class turns every
 * dangling reference into an explicit {@code WARN} via
 * {@link DatapackErrorHandler#logReferenceWarning(ResourceLocation, String)}.</p>
 *
 * <h2>Conventions</h2>
 * <ul>
 *   <li>Pure data style, mirroring {@link GunDatapackLoader#validateGuns}:
 *       the caller passes the already-loaded entries map; the entry stays
 *       registered regardless of the outcome (degradation is deferred).</li>
 *   <li>Empty entries maps return immediately (注册表缺失时静默 — a missing
 *       framework registry is a legitimate state, not a cascade of warnings).</li>
 *   <li>{@code findUnmatchedTags} is a package-private pure function so the
 *       tags-intersection rule is unit-testable without a
 *       {@link RegistryAccess}.</li>
 * </ul>
 *
 * @see DatapackErrorHandler
 * @see GunDatapackLoader
 */
public final class CrossReferenceValidator {

    private CrossReferenceValidator() {
    }

    /**
     * Validates every cross-table reference carried by a gun definition.
     *
     * <p>Checks performed (all emit {@code WARN} via
     * {@link DatapackErrorHandler#logReferenceWarning}):</p>
     * <ul>
     *   <li>{@code stats} keys exist in the {@code attribute_meta} table</li>
     *   <li>{@code traits} keys exist in the {@code traits} table</li>
     *   <li>{@code slots} keys exist in the {@code plugin_types} table</li>
     *   <li>{@code variants} keys exist in the {@code variants} table</li>
     *   <li>{@code sounds} values are registered sound events (音效事件须由
     *       模组 DeferredRegister 注册，JSON 只做绑定)</li>
     * </ul>
     *
     * @param access the reloaded registry access
     * @param guns   the loaded gun id to {@link GunDefinition} entries
     */
    public static void validateGuns(
            RegistryAccess access, Map<ResourceLocation, GunDefinition> guns) {
        validateGuns(new ReloadSharedEntries(access), guns);
    }

    /**
     * Shared-registry variant of {@link #validateGuns(RegistryAccess, Map)}:
     * reuses the reload's single {@link ReloadSharedEntries} collection so the
     * referenced tables' keysets are not re-traversed per reload phase.
     *
     * @param shared the reload's shared registry snapshot
     * @param guns   the loaded gun id to {@link GunDefinition} entries
     */
    public static void validateGuns(
            ReloadSharedEntries shared, Map<ResourceLocation, GunDefinition> guns) {
        if (guns.isEmpty()) {
            return;  // 注册表缺失时静默
        }
        Set<ResourceLocation> metaKeys = shared.keys(ModularShootRegistries.ATTRIBUTE_META_KEY);
        Set<ResourceLocation> traitKeys = shared.keys(ModularShootRegistries.TRAITS_KEY);
        Set<ResourceLocation> typeKeys = shared.keys(ModularShootRegistries.PLUGIN_TYPES_KEY);
        Set<ResourceLocation> variantKeys = shared.keys(ModularShootRegistries.VARIANTS_KEY);
        for (Map.Entry<ResourceLocation, GunDefinition> entry : guns.entrySet()) {
            ResourceLocation gunId = entry.getKey();
            GunDefinition gun = entry.getValue();
            checkTableKeys(gunId, "stats", "attribute_meta", gun.stats().keySet(), metaKeys);
            checkTableKeys(gunId, "traits", "traits", gun.traits().keySet(), traitKeys);
            checkTableKeys(gunId, "slots", "plugin_types", gun.slots().keySet(), typeKeys);
            checkTableKeys(gunId, "variants", "variants", gun.variants().keySet(), variantKeys);
            checkSounds(gunId, gun);
            checkExtraValues(gunId, gun.extraValues());
            for (DiagnosticIssue issue : GunDatapackLoader.validateDefinitionErrors(gunId, gun)) {
                DatapackErrorHandler.report(issue);
            }
        }
    }

    /**
     * Validates every cross-table reference carried by a plugin definition.
     *
     * <p>Checks performed (all emit {@code WARN}):</p>
     * <ul>
     *   <li>{@code modifiers.attribute} resolves to a registered vanilla
     *       {@code ATTRIBUTE} id (bare keys default to the
     *       {@code modularshoot} namespace, the same rule as
     *       {@code AttributeModifierService.resolveAttributeHolder})</li>
     *   <li>{@code traits} keys exist in the {@code traits} table</li>
     *   <li>{@code adds_variants} keys exist in the {@code variants} table</li>
     *   <li>{@code adds_slots} keys exist in the {@code plugin_types} table</li>
     *   <li>{@code tags} intersect at least one {@code plugin_types} tags set
     *       (无交集 → 该插件永远装不上任何枪，兑现文档承诺的 WARN)</li>
     * </ul>
     *
     * @param access  the reloaded registry access
     * @param plugins the loaded plugin id to {@link PluginDefinition} entries
     */
    public static void validatePlugins(
            RegistryAccess access, Map<ResourceLocation, PluginDefinition> plugins) {
        validatePlugins(new ReloadSharedEntries(access), plugins);
    }

    /**
     * Shared-registry variant of
     * {@link #validatePlugins(RegistryAccess, Map)}: reuses the reload's
     * single {@link ReloadSharedEntries} collection and flattens the
     * {@code plugin_types} tag union exactly once (via
     * {@link ReloadSharedEntries#allPluginTypeTags()}) instead of rebuilding
     * it for every plugin.
     *
     * @param shared  the reload's shared registry snapshot
     * @param plugins the loaded plugin id to {@link PluginDefinition} entries
     */
    public static void validatePlugins(
            ReloadSharedEntries shared, Map<ResourceLocation, PluginDefinition> plugins) {
        validatePlugins(shared, plugins, Map.of());
    }

    /**
     * Raw-resource variant of
     * {@link #validatePlugins(ReloadSharedEntries, Map)}. The tolerant modifier
     * decoder drops entries with malformed attributes, so decoded indexes no
     * longer match the source array once anything was dropped. The validator's
     * raw scan supplies the original index of each retained modifier keyed by
     * plugin id; only that mapping is used for indexed pointers. Without it
     * (direct callers or headless validation) warnings use the list-level
     * pointer {@code /modifiers} rather than a fabricated position.
     *
     * @param shared             the reload's shared registry snapshot
     * @param plugins            the loaded plugin id to {@link PluginDefinition} entries
     * @param rawModifierIndexes raw source indexes of retained modifiers, in
     *                           decoded order, keyed by plugin id
     */
    static void validatePlugins(
            ReloadSharedEntries shared, Map<ResourceLocation, PluginDefinition> plugins,
            Map<ResourceLocation, List<Integer>> rawModifierIndexes) {
        if (plugins.isEmpty()) {
            return;
        }
        Set<ResourceLocation> traitKeys = shared.keys(ModularShootRegistries.TRAITS_KEY);
        Set<ResourceLocation> variantKeys = shared.keys(ModularShootRegistries.VARIANTS_KEY);
        Set<ResourceLocation> typeKeys = shared.keys(ModularShootRegistries.PLUGIN_TYPES_KEY);
        Set<String> allTypeTags = shared.allPluginTypeTags();
        for (Map.Entry<ResourceLocation, PluginDefinition> entry : plugins.entrySet()) {
            ResourceLocation pluginId = entry.getKey();
            PluginDefinition plugin = entry.getValue();
            checkModifierAttributes(pluginId, plugin, rawModifierIndexes.get(pluginId));
            checkTableKeys(pluginId, "traits", "traits", plugin.traits().keySet(), traitKeys);
            checkTableKeys(pluginId, "adds_variants", "variants",
                    plugin.addsVariants().keySet(), variantKeys);
            checkTableKeys(pluginId, "adds_slots", "plugin_types",
                    plugin.addsSlots().keySet(), typeKeys);
            checkPluginTags(pluginId, plugin, allTypeTags);
            checkExtraValues(pluginId, plugin.extraValues());
        }
    }

    /**
     * Validates every cross-table reference carried by a variant definition.
     *
     * <p>Checks performed (all emit {@code WARN}):</p>
     * <ul>
     *   <li>{@code damage_type} (when present) is registered in the vanilla
     *       {@code DAMAGE_TYPE} registry</li>
     *   <li>{@code traits} keys exist in the {@code traits} table</li>
     *   <li>{@code stats} keys exist in the {@code attribute_meta} table</li>
     * </ul>
     *
     * @param access   the reloaded registry access
     * @param variants the loaded variant id to {@link VariantDefinition} entries
     */
    public static void validateVariants(
            RegistryAccess access, Map<ResourceLocation, VariantDefinition> variants) {
        validateVariants(new ReloadSharedEntries(access), variants);
    }

    /**
     * Shared-registry variant of
     * {@link #validateVariants(RegistryAccess, Map)}.
     *
     * @param shared   the reload's shared registry snapshot
     * @param variants the loaded variant id to {@link VariantDefinition} entries
     */
    public static void validateVariants(
            ReloadSharedEntries shared, Map<ResourceLocation, VariantDefinition> variants) {
        if (variants.isEmpty()) {
            return;
        }
        Set<ResourceLocation> traitKeys = shared.keys(ModularShootRegistries.TRAITS_KEY);
        Set<ResourceLocation> metaKeys = shared.keys(ModularShootRegistries.ATTRIBUTE_META_KEY);
        Registry<DamageType> damageTypes = shared.access().registry(Registries.DAMAGE_TYPE).orElse(null);
        for (Map.Entry<ResourceLocation, VariantDefinition> entry : variants.entrySet()) {
            ResourceLocation variantId = entry.getKey();
            VariantDefinition variant = entry.getValue();
            checkTableKeys(variantId, "traits", "traits", variant.traits().keySet(), traitKeys);
            checkTableKeys(variantId, "stats", "attribute_meta",
                    variant.stats().keySet(), metaKeys);
            variant.damageType().ifPresent(damageType -> {
                if (damageTypes != null && !damageTypes.containsKey(damageType)) {
                    DatapackErrorHandler.logReferenceWarning(variantId, "/damage_type",
                            "damage_type '" + damageType
                                    + "' is not registered in the vanilla damage type registry");
                }
            });
            if (!Double.isFinite(variant.baseWeight())) {
                DatapackErrorHandler.logReferenceWarning(variantId, "/base_weight",
                        "base_weight must be a finite number, got " + variant.baseWeight());
            }
        }
    }

    /**
     * Validates every cross-table reference carried by a shooter definition.
     *
     * <p>Checks performed (all emit {@code WARN}):</p>
     * <ul>
     *   <li>{@code attribute_binds} ids exist in the {@code attribute_meta}
     *       table (an unregistered bind silently keeps the template value at
     *       snapshot time, so a typo is worth surfacing)</li>
     * </ul>
     *
     * @param access   the reloaded registry access
     * @param shooters the loaded shooter id to {@link ShooterDefinition}
     *                 entries
     */
    public static void validateShooters(
            RegistryAccess access, Map<ResourceLocation, ShooterDefinition> shooters) {
        validateShooters(new ReloadSharedEntries(access), shooters);
    }

    /**
     * Shared-registry variant of
     * {@link #validateShooters(RegistryAccess, Map)}.
     *
     * @param shared   the reload's shared registry snapshot
     * @param shooters the loaded shooter id to {@link ShooterDefinition}
     *                 entries
     */
    public static void validateShooters(
            ReloadSharedEntries shared, Map<ResourceLocation, ShooterDefinition> shooters) {
        if (shooters.isEmpty()) {
            return;  // 注册表缺失时静默
        }
        Set<ResourceLocation> metaKeys = shared.keys(ModularShootRegistries.ATTRIBUTE_META_KEY);
        Set<ResourceLocation> traitKeys = shared.keys(ModularShootRegistries.TRAITS_KEY);
        for (Map.Entry<ResourceLocation, ShooterDefinition> entry : shooters.entrySet()) {
            ResourceLocation shooterId = entry.getKey();
            ShooterDefinition shooter = entry.getValue();
            checkTableKeys(shooterId, "stats", "attribute_meta",
                    shooter.stats().keySet(), metaKeys);
            checkTableKeys(shooterId, "traits", "traits",
                    shooter.traits().keySet(), traitKeys);
            checkTableKeys(shooterId, "attribute_binds", "attribute_meta",
                    new HashSet<>(shooter.attributeBinds()), metaKeys);
            shooter.shootSound().ifPresent(sound -> {
                if (!BuiltInRegistries.SOUND_EVENT.containsKey(sound.id())) {
                    DatapackErrorHandler.logReferenceWarning(shooterId, "/shoot_sound/id",
                            "shoot_sound id '" + sound.id()
                                    + "' references an unregistered sound event");
                }
            });
        }
    }

    /**
     * Validates state visual conditions against the {@code states} table.
     * Each {@code visual_modifiers[i].condition.state} must name a registered
     * state; missing states emit a WARN with that field path.
     *
     * @param access the reloaded registry access
     * @param states the loaded state id to definition map
     */
    public static void validateStates(
            RegistryAccess access, Map<ResourceLocation, StateDefinition> states) {
        validateStates(new ReloadSharedEntries(access), states);
    }

    /**
     * Shared-registry variant of {@link #validateStates(RegistryAccess, Map)}.
     *
     * @param shared the reload's shared registry snapshot
     * @param states the loaded state id to definition map
     */
    public static void validateStates(
            ReloadSharedEntries shared, Map<ResourceLocation, StateDefinition> states) {
        if (states.isEmpty()) {
            return;
        }
        Set<ResourceLocation> stateKeys = shared.keys(ModularShootRegistries.STATES_KEY);
        for (Map.Entry<ResourceLocation, StateDefinition> entry : states.entrySet()) {
            ResourceLocation stateId = entry.getKey();
            List<StateDefinition.StateVisualModifier> modifiers =
                    entry.getValue().visualModifiers();
            for (int i = 0; i < modifiers.size(); i++) {
                ResourceLocation referenced = modifiers.get(i).condition().state();
                if (referenced != null && !stateKeys.contains(referenced)) {
                    DatapackErrorHandler.logReferenceWarning(stateId,
                            "/visual_modifiers/" + i + "/condition/state",
                            "condition.state '" + referenced
                                    + "' is not registered in the states table");
                }
            }
        }
    }

    /**
     * Returns the tags from {@code pluginTags} that do not appear in any of
     * the per-type tag sets.
     *
     * <p>Pure function (no {@link RegistryAccess}) so the intersection rule
     * is unit-testable. Empty {@code pluginTags} yields an empty list; an
     * empty {@code typeTagSets} yields every plugin tag unchanged.</p>
     *
     * @param pluginTags   the plugin's declared tags (string form, e.g.
     *                     {@code "modularshoot:barrel"})
     * @param typeTagSets  plugin type id to that type's tag set; tags in the
     *                     same string form
     * @return the unmatched tags in the input set's iteration order; empty
     *         when every tag appears in at least one type's tag set
     */
    static List<String> findUnmatchedTags(
            Set<String> pluginTags, Map<ResourceLocation, Set<String>> typeTagSets) {
        if (pluginTags.isEmpty()) {
            return List.of();
        }
        Set<String> allTypeTags = typeTagSets.values().stream()
                .flatMap(Set::stream)
                .collect(Collectors.toSet());
        return pluginTags.stream()
                .filter(tag -> !allTypeTags.contains(tag))
                .toList();
    }

    /**
     * Pure: true when the plugin's tags match no plugin type's tag set
     * (the plugin can never be installed on any gun). Empty tag sets
     * never match.
     *
     * @param pluginTags  the plugin's declared tags (string form)
     * @param typeTagSets plugin type id to that type's tag set
     * @return {@code true} when every plugin tag is absent from every type's
     *         tag set; {@code false} when at least one tag matches or the
     *         plugin declares no tags
     */
    static boolean matchesNoType(
            Set<String> pluginTags, Map<ResourceLocation, Set<String>> typeTagSets) {
        if (pluginTags.isEmpty()) {
            return false;
        }
        List<String> unmatched = findUnmatchedTags(pluginTags, typeTagSets);
        return unmatched.size() == pluginTags.size();
    }

    /**
     * Emits a {@code WARN} per map key that is not registered in its target
     * table.
     *
     * @param id         the entry id carrying the reference
     * @param field      the referencing field name (e.g. {@code "stats"})
     * @param table      the target table name (e.g. {@code "attribute_meta"})
     * @param keys       the referencing keys
     * @param registered the target table's registered id set
     */
    private static void checkTableKeys(
            ResourceLocation id, String field, String table,
            Set<ResourceLocation> keys, Set<ResourceLocation> registered) {
        for (ResourceLocation key : keys) {
            if (!registered.contains(key)) {
                DatapackErrorHandler.logReferenceWarning(id, pointer(field, key),
                        field + " key '" + key + "' is not registered in the "
                                + table + " table");
            }
        }
    }

    /** Builds an RFC 6901 style pointer for a map key under a top-level field. */
    private static String pointer(String field, Object key) {
        return "/" + field + "/" + escapeToken(String.valueOf(key));
    }

    private static String escapeToken(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }

    /**
     * Checks that extension values carry finite numbers. {@code extra_values}
     * keys are free-form namespaced extension names, not references to a
     * framework table, so unknown keys are valid and never warned.
     */
    private static void checkExtraValues(
            ResourceLocation id, Map<ResourceLocation, Double> extraValues) {
        for (Map.Entry<ResourceLocation, Double> entry : extraValues.entrySet()) {
            Double value = entry.getValue();
            if (value == null || !Double.isFinite(value)) {
                DatapackErrorHandler.logReferenceWarning(id,
                        pointer("extra_values", entry.getKey()),
                        "extra_values value for '" + entry.getKey()
                                + "' must be a finite number, got " + value);
            }
        }
    }

    /**
     * Emits a {@code WARN} per sound binding whose event id is not a
     * registered sound event.
     *
     * <p>Sound events must be registered by a mod's {@code DeferredRegister}
     * (plus {@code sounds.json}); the datapack JSON only binds them, so an
     * unregistered id is a datapack-author typo worth surfacing.</p>
     *
     * @param gunId the gun id carrying the bindings
     * @param gun   the gun definition to check
     */
    private static void checkSounds(ResourceLocation gunId, GunDefinition gun) {
        for (Map.Entry<String, ResourceLocation> binding : gun.sounds().entrySet()) {
            ResourceLocation event = binding.getValue();
            if (!BuiltInRegistries.SOUND_EVENT.containsKey(event)) {
                DatapackErrorHandler.logReferenceWarning(gunId,
                        pointer("sounds", binding.getKey()),
                        "sound slot '" + binding.getKey()
                                + "' references unregistered sound event '" + event
                                + "'; sound events must be registered by a mod's DeferredRegister");
            }
        }
    }

    /**
     * Emits a {@code WARN} per plugin modifier whose attribute id is not
     * registered in the vanilla {@code ATTRIBUTE} registry.
     *
     * <p>{@link PluginModifier#attribute()} is already a resolved
     * {@link ResourceLocation} (bare keys received the {@code modularshoot}
     * namespace at decode time), so the check uses the id verbatim; the
     * shared registration predicate is
     * {@link AttributeBindsDegradationHandler#isAttributeRegistered}.</p>
     *
     * @param pluginId     the plugin id carrying the modifiers
     * @param plugin       the plugin definition to check
     * @param rawIndexes   raw source indexes of the retained modifiers, or
     *                     {@code null} when no raw scan is available
     */
    private static void checkModifierAttributes(ResourceLocation pluginId, PluginDefinition plugin,
                                                List<Integer> rawIndexes) {
        List<PluginModifier> modifiers = plugin.modifiers();
        boolean indexed = rawIndexes != null && rawIndexes.size() == modifiers.size();
        for (int i = 0; i < modifiers.size(); i++) {
            PluginModifier modifier = modifiers.get(i);
            if (!AttributeBindsDegradationHandler.isAttributeRegistered(modifier.attribute())) {
                DatapackErrorHandler.logReferenceWarning(pluginId,
                        indexed ? "/modifiers/" + rawIndexes.get(i) + "/attribute" : "/modifiers",
                        "modifier attribute '" + modifier.attribute()
                                + "' is not registered in the vanilla attribute registry");
            }
        }
    }

    /**
     * Emits a {@code WARN} when the plugin's tags intersect no plugin type's
     * tag set (the plugin can never be installed on any gun).
     *
     * <p>The flattened {@code allTypeTags} union is computed once per reload
     * by {@link ReloadSharedEntries#allPluginTypeTags()} and reused across all
     * plugins, so the type-tag set is not rebuilt per plugin.</p>
     *
     * @param pluginId    the plugin id carrying the tags
     * @param plugin      the plugin definition to check
     * @param allTypeTags the flattened union of every plugin type's tag set
     *                    (string form)
     */
    private static void checkPluginTags(
            ResourceLocation pluginId, PluginDefinition plugin,
            Set<String> allTypeTags) {
        Set<String> pluginTags = plugin.tags().stream()
                .map(ResourceLocation::toString)
                .collect(Collectors.toSet());
        if (!pluginTags.isEmpty() && pluginTags.stream().noneMatch(allTypeTags::contains)) {
            DatapackErrorHandler.logReferenceWarning(pluginId, "/tags",
                    "tags " + pluginTags + " match no plugin type's tags; "
                            + "the plugin cannot be installed on any gun");
        }
    }
}
