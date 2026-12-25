package org.yanbwe.modularshoot.datapack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.registry.FrameworkIds;

/**
 * Shared deduplication rule for plugin attribute modifiers.
 *
 * <p>Vanilla attribute modifiers are identified by the pair
 * {@code (attribute, modifierId)}. All modifiers contributed by one installed
 * plugin instance share one stable runtime modifier id, so two entries that
 * target the same normalized attribute with that id collide; the later entry
 * wins. Entries with a different modifier id (another plugin instance or
 * another plugin) never collide and are all retained, even when they target
 * the same attribute.</p>
 *
 * <p>Attribute ids are normalized through {@link FrameworkIds#tryParse(String)}
 * before comparison, so aliases such as {@code fire_rate} and
 * {@code modularshoot:fire_rate} resolve to the same key. Both
 * {@code PluginDatapackLoader} (load-time validation) and
 * {@code AttributeModifierService} (runtime merge) call this class so the
 * warned and the mounted result are identical.</p>
 */
public final class PluginModifierMerger {

    private PluginModifierMerger() {
    }

    /**
     * One modifier together with its runtime identity.
     *
     * @param attribute normalized target attribute id
     * @param modifierId runtime modifier id shared by one plugin instance
     * @param modifier  the original modifier declaration
     */
    public record Keyed(ResourceLocation attribute, ResourceLocation modifierId,
                        PluginModifier modifier) {
        public Keyed {
            Objects.requireNonNull(attribute, "attribute");
            Objects.requireNonNull(modifierId, "modifierId");
            Objects.requireNonNull(modifier, "modifier");
        }
    }

    /**
     * Result of merging a modifier list.
     *
     * @param effective  surviving entries in last-write order
     * @param superseded earlier entries replaced by a later entry with the
     *                   same {@code (attribute, modifierId)} key
     */
    public record Result(List<Keyed> effective, List<Keyed> superseded) {
        public Result {
            effective = List.copyOf(effective);
            superseded = List.copyOf(superseded);
        }
    }

    /**
     * Normalizes a decoded attribute id. Illegal legacy values are returned
     * unchanged so callers can still compare or report them without throwing.
     *
     * @param attribute the attribute id to normalize
     * @return the normalized id, or the input when it cannot be parsed
     */
    public static ResourceLocation normalizeAttribute(ResourceLocation attribute) {
        Objects.requireNonNull(attribute, "attribute");
        return FrameworkIds.tryParse(attribute.toString()).result().orElse(attribute);
    }

    /**
     * Builds the keyed entries for one plugin instance whose modifiers all
     * share the given runtime modifier id.
     *
     * @param modifierId the stable runtime modifier id of the instance
     * @param modifiers  declared modifiers in JSON order
     * @return keyed entries in declaration order
     */
    public static List<Keyed> keyForInstance(
            ResourceLocation modifierId, List<PluginModifier> modifiers) {
        Objects.requireNonNull(modifierId, "modifierId");
        Objects.requireNonNull(modifiers, "modifiers");
        List<Keyed> keyed = new ArrayList<>(modifiers.size());
        for (PluginModifier modifier : modifiers) {
            Objects.requireNonNull(modifier, "modifier");
            keyed.add(new Keyed(normalizeAttribute(modifier.attribute()), modifierId, modifier));
        }
        return keyed;
    }

    /**
     * Merges keyed modifiers: later entries replace earlier entries with the
     * same normalized {@code (attribute, modifierId)} key; every other entry
     * is retained.
     *
     * @param entries keyed entries in declaration order
     * @return effective and superseded entries
     */
    public static Result merge(List<Keyed> entries) {
        Objects.requireNonNull(entries, "entries");
        Map<Key, Integer> winnerIndexes = new LinkedHashMap<>();
        for (int i = 0; i < entries.size(); i++) {
            Keyed entry = Objects.requireNonNull(entries.get(i), "entry");
            Key key = new Key(normalizeAttribute(entry.attribute()), entry.modifierId());
            // Later wins and takes the later position in the effective order.
            winnerIndexes.remove(key);
            winnerIndexes.put(key, i);
        }
        List<Keyed> superseded = new ArrayList<>();
        for (int i = 0; i < entries.size(); i++) {
            Keyed entry = entries.get(i);
            Key key = new Key(normalizeAttribute(entry.attribute()), entry.modifierId());
            if (winnerIndexes.get(key) != i) {
                superseded.add(entry);
            }
        }
        List<Keyed> effective = new ArrayList<>(winnerIndexes.size());
        for (Integer index : winnerIndexes.values()) {
            effective.add(entries.get(index));
        }
        return new Result(effective, superseded);
    }

    /**
     * Convenience overload for one plugin instance.
     *
     * @param modifierId the stable runtime modifier id of the instance
     * @param modifiers  declared modifiers in JSON order
     * @return effective and superseded entries
     */
    public static Result mergeForInstance(
            ResourceLocation modifierId, List<PluginModifier> modifiers) {
        return merge(keyForInstance(modifierId, modifiers));
    }

    private record Key(ResourceLocation attribute, ResourceLocation modifierId) {
    }
}
