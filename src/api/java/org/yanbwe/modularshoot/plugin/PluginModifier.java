package org.yanbwe.modularshoot.plugin;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;
import org.yanbwe.modularshoot.registry.FrameworkIdCodec;
import org.yanbwe.modularshoot.registry.FrameworkIds;

/**
 * A single attribute modifier applied by an installed plugin.
 *
 * <p>Each modifier targets one attribute and applies an arithmetic
 * {@link Operation} with the supplied {@code value}. The target is decoded
 * with {@link FrameworkIds}: the {@code attribute} value is decoded as a
 * string first and then parsed by {@link FrameworkIds#tryParse(String)}; a
 * bare key such as {@code "fire_rate"}
 * resolves to {@code modularshoot:fire_rate}, while an explicit namespace
 * (e.g. {@code "minecraft:movement_speed"} or {@code "examplemod:custom"})
 * is preserved. The decoded {@link ResourceLocation} is carried as-is; no
 * runtime code adds a namespace to a raw string. The {@code Operation} enum
 * mirrors the three vanilla
 * {@code net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation}
 * modes but uses shorter JSON names so datapack authors do not have to type
 * the verbose vanilla identifiers.</p>
 *
 * @param attribute resolved target attribute id (e.g. {@code modularshoot:fire_rate})
 * @param operation arithmetic operation applied to the attribute
 * @param value     the modifier amount
 */
public record PluginModifier(ResourceLocation attribute, Operation operation, double value) {

    public static final Codec<PluginModifier> CODEC = RecordCodecBuilder.create(
            instance -> instance.group(
                    FrameworkIdCodec.CODEC.fieldOf("attribute").forGetter(PluginModifier::attribute),
                    Operation.CODEC.fieldOf("operation").forGetter(PluginModifier::operation),
                    Codec.DOUBLE.fieldOf("value").forGetter(PluginModifier::value)
            ).apply(instance, PluginModifier::new)
    );

    /**
     * Tolerant list codec used by {@link PluginDefinition#CODEC}: each entry's
     * {@code attribute} is read as a raw string and parsed with
     * {@link FrameworkIds#tryParse(String)}. Entries whose attribute is not a
     * legal framework id are skipped individually; the remaining modifiers and
     * the enclosing plugin definition stay valid. The datapack validator
     * reports the skipped entries with their field paths from the raw JSON.
     */
    static final Codec<List<PluginModifier>> TOLERANT_LIST_CODEC = RawModifier.CODEC.listOf()
            .xmap(PluginModifier::fromRawList, PluginModifier::toRawList);

    /** Wire form whose attribute is still an unparsed string. */
    record RawModifier(String attribute, Operation operation, double value) {
        static final Codec<RawModifier> CODEC = RecordCodecBuilder.create(
                instance -> instance.group(
                        Codec.STRING.fieldOf("attribute").forGetter(RawModifier::attribute),
                        Operation.CODEC.fieldOf("operation").forGetter(RawModifier::operation),
                        Codec.DOUBLE.fieldOf("value").forGetter(RawModifier::value)
                ).apply(instance, RawModifier::new)
        );
    }

    /**
     * Parses a raw attribute string into a normalized attribute id.
     *
     * @param raw the attribute string as written in JSON
     * @return the normalized id, or empty when the string is illegal
     */
    public static Optional<ResourceLocation> parseAttribute(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return FrameworkIds.tryParse(raw).result();
    }

    private static List<PluginModifier> fromRawList(List<RawModifier> raw) {
        return raw.stream()
                .flatMap(entry -> parseAttribute(entry.attribute())
                        .map(attribute -> new PluginModifier(
                                attribute, entry.operation(), entry.value()))
                        .stream())
                .toList();
    }

    private static List<RawModifier> toRawList(List<PluginModifier> modifiers) {
        return modifiers.stream()
                .map(modifier -> new RawModifier(
                        modifier.attribute().toString(), modifier.operation(), modifier.value()))
                .toList();
    }

    /**
     * Arithmetic operation a {@link PluginModifier} applies to its target
     * attribute.
     *
     * <p>Each constant maps to a vanilla
     * {@code net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation}:
     * <ul>
     *   <li>{@link #ADD} ({@code "add"}) &rarr; {@code ADD_VALUE} &mdash; adds
     *       the value to the attribute's base value.</li>
     *   <li>{@link #MULTIPLY} ({@code "multiply"}) &rarr;
     *       {@code ADD_MULTIPLIED_BASE} &mdash; adds {@code value * base} to
     *       the base value.</li>
     *   <li>{@link #MULTIPLY_TOTAL} ({@code "multiply_total"}) &rarr;
     *       {@code ADD_MULTIPLIED_TOTAL} &mdash; multiplies the final result
     *       by {@code (1 + value)}.</li>
     * </ul>
     */
    public enum Operation implements StringRepresentable {
        ADD("add"),
        MULTIPLY("multiply"),
        MULTIPLY_TOTAL("multiply_total");

        public static final Codec<Operation> CODEC = StringRepresentable.fromEnum(Operation::values);

        private final String name;

        Operation(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return this.name;
        }
    }
}
