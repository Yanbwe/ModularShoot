package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBindingRegistry;

/**
 * Post-reload validator for the item binding tables
 * ({@code modularshoot:gun_items} / {@code modularshoot:plugin_items}).
 *
 * <p>A binding entry references two external ids: the bound item id (a
 * vanilla {@code ITEM} registry entry) and the binding target (a
 * {@code guns} or {@code plugins} table entry). A typo in either id
 * registered fine before — the entry was accepted but the binding silently
 * resolved to nothing at runtime. This class turns every dangling reference
 * into an explicit {@code WARN} via
 * {@link DatapackErrorHandler#logReferenceWarning(ResourceLocation, String)},
 * following the exact conventions of {@link CrossReferenceValidator}: the
 * entry stays registered regardless of the outcome (degradation is deferred,
 * 降级模式).</p>
 *
 * <h2>Conventions</h2>
 * <ul>
 *   <li>Pure data style mirroring {@link CrossReferenceValidator#validateGuns}:
 *       the caller passes the already-loaded entries map.</li>
 *   <li>Empty entries maps return immediately (注册表缺失时静默 — a missing
 *       binding table is a legitimate state, not a cascade of warnings).</li>
 *   <li>{@code findDuplicateItemKeys} is a package-private pure function so
 *       the duplicate-binding rule ("同一物品 ID 出现多个绑定 → WARN +
 *       字典序最小键胜出") is unit-testable without a
 *       {@link RegistryAccess}.</li>
 *   <li>Java-API bindings  take priority over
 *       datapack bindings for the same item id (注册表服务语义): a datapack
 *       entry shadowed by a Java-API binding is flagged with a
 *       {@code WARN}.</li>
 * </ul>
 *
 * @see DatapackErrorHandler
 * @see CrossReferenceValidator
 * @see GunItemBinding
 * @see PluginItemBinding
 */
public final class ItemBindingValidator {

    private ItemBindingValidator() {
    }

    /**
     * Validates every {@code gun_items} binding entry.
     *
     * <p>Checks performed (all emit {@code WARN} via
     * {@link DatapackErrorHandler#logReferenceWarning}):</p>
     * <ul>
     *   <li>{@code item} exists in the vanilla {@code ITEM} registry
     *       (绑定物品不存在时条目保留但运行时绑定不生效)</li>
     *   <li>{@code gun} exists in the known gun id set — the union of the
     *       {@code guns} table keys, the Java-API-registered gun ids and the
     *       ids of snapshot providers
     *       ({@link DefinitionResolver#getAllIds(DefinitionResolver.Kind, Set)}).
     *       Query-time providers answer one id at a time and cannot be
     *       enumerated, so their ids are not part of the set.</li>
     *   <li>a bound item id appears in at most one entry — the entry with the
     *       lexicographically smallest key wins, every other entry for the
     *       same item id warns (同一物品 ID 重复绑定，字典序最小键胜出)</li>
     *   <li>the bound item id is not already bound via the Java API —
     *       when it is, the Java-API binding wins at runtime and this entry
     *       is shadowed (与 Java API 绑定冲突，Java API 优先)</li>
     * </ul>
     *
     * @param access  the reloaded registry access
     * @param entries the loaded binding-table key to {@link GunItemBinding}
     *                entries
     */
    public static void validateGunBindings(
            RegistryAccess access, Map<ResourceLocation, GunItemBinding> entries) {
        validateGunBindings(new ReloadSharedEntries(access), entries);
    }

    /**
     * Shared-registry variant of {@link #validateGunBindings(RegistryAccess,
     * Map)}: derives the known gun id set from the reload's single
     * {@link ReloadSharedEntries} collection, so the {@code guns} registry's
     * keyset is not re-traversed per reload phase.
     *
     * @param shared  the reload's shared registry snapshot
     * @param entries the loaded binding-table key to {@link GunItemBinding}
     *                entries
     */
    public static void validateGunBindings(
            ReloadSharedEntries shared, Map<ResourceLocation, GunItemBinding> entries) {
        if (entries.isEmpty()) {
            return;  // 注册表缺失时静默
        }
        // Known gun ids = datapack keys ∪ Java API ids ∪ snapshot provider ids.
        Set<ResourceLocation> gunKeys = new HashSet<>(DefinitionResolver.getAllIds(
                DefinitionResolver.GUNS, shared.keys(ModularShootRegistries.GUNS_KEY)));
        Set<ResourceLocation> javaApiItemIds = GunItemBindingRegistry.getJavaApiBindings()
                .values().stream().map(GunItemBinding::itemId).collect(Collectors.toSet());
        for (Map.Entry<ResourceLocation, GunItemBinding> entry : entries.entrySet()) {
            ResourceLocation key = entry.getKey();
            GunItemBinding binding = entry.getValue();
            if (!BuiltInRegistries.ITEM.containsKey(binding.itemId())) {
                DatapackErrorHandler.logReferenceWarning(key, "/item",
                        "Bound item not found: " + binding.itemId());
            }
            if (javaApiItemIds.contains(binding.itemId())) {
                DatapackErrorHandler.logReferenceWarning(key, "/item",
                        "Conflict with Java API binding; Java API takes priority: "
                                + binding.itemId());
            }
        }
        for (ResourceLocation unknownGunKey : findBindingsWithUnknownGunId(entries, gunKeys)) {
            DatapackErrorHandler.logReferenceWarning(unknownGunKey, "/gun",
                    "Bound gun not found: " + entries.get(unknownGunKey).gunId());
        }
        warnDuplicateBindings(entries, GunItemBinding::itemId);
    }

    /**
     * Validates every {@code plugin_items} binding entry — fully symmetric to
     * {@link #validateGunBindings} against the {@code plugins} table;
     * the Java-API conflict check likewise
     * mirrors the gun variant.
     *
     * @param access  the reloaded registry access
     * @param entries the loaded binding-table key to {@link PluginItemBinding}
     *                entries
     */
    public static void validatePluginBindings(
            RegistryAccess access, Map<ResourceLocation, PluginItemBinding> entries) {
        validatePluginBindings(new ReloadSharedEntries(access), entries);
    }

    /**
     * Shared-registry variant of
     * {@link #validatePluginBindings(RegistryAccess, Map)}: derives the known
     * plugin id set from the reload's single {@link ReloadSharedEntries}
     * collection, so the {@code plugins} registry's keyset is not re-traversed
     * per reload phase.
     *
     * @param shared  the reload's shared registry snapshot
     * @param entries the loaded binding-table key to {@link PluginItemBinding}
     *                entries
     */
    public static void validatePluginBindings(
            ReloadSharedEntries shared, Map<ResourceLocation, PluginItemBinding> entries) {
        if (entries.isEmpty()) {
            return;  // 注册表缺失时静默
        }
        // Known plugin ids = datapack keys ∪ Java API ids ∪ snapshot provider ids.
        Set<ResourceLocation> pluginKeys = new HashSet<>(DefinitionResolver.getAllIds(
                DefinitionResolver.PLUGINS, shared.keys(ModularShootRegistries.PLUGINS_KEY)));
        Set<ResourceLocation> javaApiItemIds = PluginItemBindingRegistry.getJavaApiBindings()
                .values().stream().map(PluginItemBinding::itemId).collect(Collectors.toSet());
        for (Map.Entry<ResourceLocation, PluginItemBinding> entry : entries.entrySet()) {
            ResourceLocation key = entry.getKey();
            PluginItemBinding binding = entry.getValue();
            if (!BuiltInRegistries.ITEM.containsKey(binding.itemId())) {
                DatapackErrorHandler.logReferenceWarning(key, "/item",
                        "Bound item not found: " + binding.itemId());
            }
            if (javaApiItemIds.contains(binding.itemId())) {
                DatapackErrorHandler.logReferenceWarning(key, "/item",
                        "Conflict with Java API binding; Java API takes priority: "
                                + binding.itemId());
            }
        }
        for (ResourceLocation unknownPluginKey :
                findBindingsWithUnknownPluginId(entries, pluginKeys)) {
                DatapackErrorHandler.logReferenceWarning(unknownPluginKey, "/plugin",
                        "Bound plugin not found: " + entries.get(unknownPluginKey).pluginId());
        }
        warnDuplicateBindings(entries, PluginItemBinding::itemId);
    }

    /**
     * Returns the keys of all gun-binding entries whose target gun id is not
     * in the known gun id set ("Bound gun not found").
     *
     * <p>The known set must be the union of the datapack {@code guns}
     * registry keys, the Java-API-registered gun ids and the snapshot
     * provider ids: a binding pointing at any of them is effective at runtime
     * and must not be flagged. Query-time provider ids are not enumerable
     * and therefore not part of the set.</p>
     *
     * <p>Pure function (no {@link RegistryAccess}) so the rule is
     * unit-testable. The result follows the entries map's iteration order;
     * empty {@code entries} or a fully-known set yields an empty list.</p>
     *
     * @param entries      the binding-table key to {@link GunItemBinding}
     *                     map
     * @param knownGunIds  the known gun ids (datapack ∪ Java API)
     * @return the keys whose binding's {@code gunId} is absent from
     *         {@code knownGunIds}, in the entries map's iteration order
     */
    static List<ResourceLocation> findBindingsWithUnknownGunId(
            Map<ResourceLocation, GunItemBinding> entries, Set<ResourceLocation> knownGunIds) {
        return entries.entrySet().stream()
                .filter(e -> !knownGunIds.contains(e.getValue().gunId()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * Returns the keys of all plugin-binding entries whose target plugin id
     * is not in the known plugin id set — symmetric counterpart of
     * {@link #findBindingsWithUnknownGunId} against the {@code plugins}
     * table.
     *
     * <p>The known set is the complete plugin id enumeration of
     * {@link org.yanbwe.modularshoot.plugin.PluginRegistry}: datapack keys,
     * Java API ids and snapshot provider ids. The function is extracted
     * purely for symmetry with the gun variant so the inlined check stays
     * unit-testable and consistent.</p>
     *
     * @param entries          the binding-table key to {@link PluginItemBinding}
     *                         map
     * @param knownPluginIds   the known plugin ids (datapack, Java API and
     *                         snapshot provider ids)
     * @return the keys whose binding's {@code pluginId} is absent from
     *         {@code knownPluginIds}, in the entries map's iteration order
     */
    static List<ResourceLocation> findBindingsWithUnknownPluginId(
            Map<ResourceLocation, PluginItemBinding> entries,
            Set<ResourceLocation> knownPluginIds) {
        return entries.entrySet().stream()
                .filter(e -> !knownPluginIds.contains(e.getValue().pluginId()))
                .map(Map.Entry::getKey)
                .toList();
    }

    /**
     * Returns the keys of all duplicate binding entries, excluding the
     * lexicographically smallest key of each duplicate group.
     *
     * <p>Pure function (no {@link RegistryAccess}) so the duplicate-binding
     * rule is unit-testable. Keys sharing one {@code itemId} form a group;
     * when a group holds more than one entry, the smallest key (by
     * {@link ResourceLocation} natural order) is kept and every other key is
     * returned. The result follows the entries map's iteration order.</p>
     *
     * <p>Empty {@code entries} yields an empty list.</p>
     *
     * @param entries          the binding-table key to entry map (item id
     *                         extracted from the values)
     * @param itemIdExtractor  extracts the bound item id from an entry
     * @param <T>              the binding entry type
     * @return the non-smallest keys of every duplicate group, in the entries
     *         map's iteration order; empty when no item id is bound more than
     *         once
     */
    static <T> List<ResourceLocation> findDuplicateItemKeys(
            Map<ResourceLocation, ? extends T> entries,
            Function<T, ResourceLocation> itemIdExtractor) {
        if (entries.isEmpty()) {
            return List.of();
        }
        // 按 itemId 分组，组内保持 entries 遍历顺序
        Map<ResourceLocation, List<ResourceLocation>> keysByItem = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, ? extends T> entry : entries.entrySet()) {
            ResourceLocation itemId = itemIdExtractor.apply(entry.getValue());
            keysByItem.computeIfAbsent(itemId, k -> new ArrayList<>()).add(entry.getKey());
        }
        List<ResourceLocation> duplicates = new ArrayList<>();
        for (List<ResourceLocation> keys : keysByItem.values()) {
            if (keys.size() > 1) {
                ResourceLocation smallest =
                        keys.stream().min(ResourceLocation::compareTo).orElseThrow();
                for (ResourceLocation key : keys) {
                    if (!key.equals(smallest)) {
                        duplicates.add(key);
                    }
                }
            }
        }
        return duplicates;
    }

    /**
     * Emits a {@code WARN} per duplicate binding entry (保留字典序最小 key,
     * 其余 WARN).
     *
     * @param entries          the binding-table key to entry map
     * @param itemIdExtractor  extracts the bound item id from an entry
     * @param <T>              the binding entry type
     */
    private static <T> void warnDuplicateBindings(
            Map<ResourceLocation, ? extends T> entries,
            Function<T, ResourceLocation> itemIdExtractor) {
        for (ResourceLocation duplicateKey : findDuplicateItemKeys(entries, itemIdExtractor)) {
            ResourceLocation itemId = itemIdExtractor.apply(entries.get(duplicateKey));
            DatapackErrorHandler.logReferenceWarning(duplicateKey, "/item",
                    "Duplicate binding for item id: " + itemId
                            + " (lexicographically smallest entry key wins; this binding is ignored)");
        }
    }
}
