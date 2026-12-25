package org.yanbwe.modularshoot.datapack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginModifier;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.FrameworkIds;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.shooting.FireRateMath;
import org.yanbwe.modularshoot.state.StateDefinition;

/**
 * Read-only datapack validator backing {@code /modularshoot validate} and the
 * post-reload diagnostics.
 *
 * <p>For each of the ten framework registries the validator lists every raw
 * JSON file under {@code data/<namespace>/modularshoot/<registry>/}, parses it
 * with the same codec used by registry loading and keeps going after a
 * failure, so one pass reports every broken file. Each file is also scanned
 * for unknown fields ({@link SchemaValidator}) and field-level defects that
 * the tolerant decoders handle (invalid modifier attributes, duplicate
 * modifiers, invalid {@code fire_rate}). Afterwards the cross-table checks run
 * against the loaded registries and their warnings are captured into the same
 * report, attributed to the registry that declares the broken reference.</p>
 *
 * <p>The resulting {@link ValidationReport} carries per-registry load counts
 * ({@link ValidationReport#sourceStats()}); {@link DatapackLoadSummary}
 * formats them and includes WARN issues in the warning count.</p>
 */
public final class DatapackValidator {

    /** All framework registries in canonical reporting order. */
    public static final List<String> REGISTRIES = List.of(
            "guns", "plugins", "plugin_types", "traits", "states",
            "attribute_meta", "variants", "gun_items", "plugin_items", "shooters");

    private static final ResourceLocation FIRE_RATE = GunDatapackLoader.FIRE_RATE_ATTRIBUTE;

    private DatapackValidator() {
    }

    private record RegistrySpec<T>(String path, ResourceKey<Registry<T>> key, Codec<T> codec) {
    }

    private static final List<RegistrySpec<?>> SPECS = List.of(
            new RegistrySpec<>("guns", ModularShootRegistries.GUNS_KEY, GunDefinition.CODEC),
            new RegistrySpec<>("plugins", ModularShootRegistries.PLUGINS_KEY, PluginDefinition.CODEC),
            new RegistrySpec<>("plugin_types", ModularShootRegistries.PLUGIN_TYPES_KEY, PluginTypeDefinition.CODEC),
            new RegistrySpec<>("traits", ModularShootRegistries.TRAITS_KEY, Trait.CODEC),
            new RegistrySpec<>("states", ModularShootRegistries.STATES_KEY, StateDefinition.CODEC),
            new RegistrySpec<>("attribute_meta", ModularShootRegistries.ATTRIBUTE_META_KEY, AttributeMeta.CODEC),
            new RegistrySpec<>("variants", ModularShootRegistries.VARIANTS_KEY, VariantDefinition.CODEC),
            new RegistrySpec<>("gun_items", ModularShootRegistries.GUN_ITEMS_KEY, GunItemBinding.CODEC),
            new RegistrySpec<>("plugin_items", ModularShootRegistries.PLUGIN_ITEMS_KEY, PluginItemBinding.CODEC),
            new RegistrySpec<>("shooters", ModularShootRegistries.SHOOTERS_KEY, ShooterDefinition.CODEC));

    private record Entries(
            Map<ResourceLocation, GunDefinition> guns,
            Map<ResourceLocation, PluginDefinition> plugins,
            Map<ResourceLocation, PluginTypeDefinition> pluginTypes,
            Map<ResourceLocation, Trait> traits,
            Map<ResourceLocation, StateDefinition> states,
            Map<ResourceLocation, AttributeMeta> attributeMeta,
            Map<ResourceLocation, VariantDefinition> variants,
            Map<ResourceLocation, GunItemBinding> gunItems,
            Map<ResourceLocation, PluginItemBinding> pluginItems,
            Map<ResourceLocation, ShooterDefinition> shooters) {
    }

    /**
     * Validates all raw files with strict mode taken from configuration.
     *
     * @param resources current resource manager
     * @param access    current registry access
     * @return the complete report
     */
    public static ValidationReport validate(ResourceManager resources, RegistryAccess access) {
        return validate(resources, access, SchemaValidator.isStrictDataEnabled());
    }

    /**
     * Validates all raw files without pending registry-loader errors.
     *
     * @param resources current resource manager
     * @param access    current registry access
     * @param strict    whether unknown fields are errors
     * @return the complete report
     */
    public static ValidationReport validate(
            ResourceManager resources, RegistryAccess access, boolean strict) {
        return validate(resources, access, strict, List.of());
    }

    /**
     * Validates all raw files and includes errors collected by the registry
     * loader during the preceding load.
     *
     * @param resources   current resource manager, or {@code null} to skip raw
     *                    file scanning (headless reload)
     * @param access      current registry access
     * @param strict      whether unknown fields are errors
     * @param loadErrors  errors collected by the narrow registry mixin
     * @return the complete report
     */
    public static ValidationReport validate(ResourceManager resources, RegistryAccess access,
                                            boolean strict, List<DatapackLoadErrors.LoadError> loadErrors) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(loadErrors, "loadErrors");
        if (resources == null) {
            return validateWithoutResources(new ReloadSharedEntries(access), access, strict, loadErrors);
        }
        ValidationReport report = new ValidationReport();
        Map<String, List<DatapackLoadErrors.LoadError>> errorsByRegistry = new HashMap<>();
        for (DatapackLoadErrors.LoadError error : loadErrors) {
            errorsByRegistry.computeIfAbsent(error.registry().getPath(), ignored -> new ArrayList<>())
                    .add(error);
        }
        Map<ResourceLocation, List<Integer>> modifierRawIndexes = new HashMap<>();
        for (RegistrySpec<?> spec : SPECS) {
            scanSpec(spec, resources, report,
                    errorsByRegistry.getOrDefault(spec.path(), List.of()), strict,
                    modifierRawIndexes);
        }
        runCrossChecks(new ReloadSharedEntries(access), entriesFrom(access), report, true,
                modifierRawIndexes);
        return report;
    }

    /**
     * Builds a report from already loaded registries and loader errors without
     * reading raw resources. Used by headless reload tests and as a fallback
     * when no resource manager is available.
     *
     * @param shared     shared reload snapshot (registries are traversed at most once)
     * @param access     current registry access
     * @param strict     whether unknown fields are errors (no raw scan happens)
     * @param loadErrors errors collected by the registry loader
     * @return the report with stats and cross-table diagnostics
     */
    public static ValidationReport validateWithoutResources(
            ReloadSharedEntries shared, RegistryAccess access, boolean strict,
            List<DatapackLoadErrors.LoadError> loadErrors) {
        Objects.requireNonNull(shared, "shared");
        Objects.requireNonNull(loadErrors, "loadErrors");
        ValidationReport report = new ValidationReport();
        Entries entries = entriesFrom(shared);
        Map<String, Integer> failures = new HashMap<>();
        for (DatapackLoadErrors.LoadError error : loadErrors) {
            failures.merge(error.registry().getPath(), 1, Integer::sum);
        }
        recordStats(report, "guns", entries.guns().size(), failures);
        recordStats(report, "plugins", entries.plugins().size(), failures);
        recordStats(report, "plugin_types", entries.pluginTypes().size(), failures);
        recordStats(report, "traits", entries.traits().size(), failures);
        recordStats(report, "states", entries.states().size(), failures);
        recordStats(report, "attribute_meta", entries.attributeMeta().size(), failures);
        recordStats(report, "variants", entries.variants().size(), failures);
        recordStats(report, "gun_items", entries.gunItems().size(), failures);
        recordStats(report, "plugin_items", entries.pluginItems().size(), failures);
        recordStats(report, "shooters", entries.shooters().size(), failures);
        for (DatapackLoadErrors.LoadError error : loadErrors) {
            report.record(new DiagnosticIssue(DiagnosticIssue.Severity.ERROR,
                    error.registry().getPath(), error.id(), inferPointer(error.message()),
                    DiagnosticIssue.CODE_LOAD_ERROR,
                    "Failed to load " + error.filePath() + " (" + error.registry() + "): "
                            + error.message()));
        }
        // No raw files were scanned, so raw modifier positions are unknown.
        // Cross-checks fall back to a list-level pointer instead of guessing
        // from the tolerant decoded list.
        runCrossChecks(shared, entries, report, false, Map.of());
        return report;
    }

    private static void recordStats(ValidationReport report, String path,
                                    int succeeded, Map<String, Integer> failures) {
        int failed = failures.getOrDefault(path, 0);
        report.recordSourceStats(path, succeeded + failed, succeeded, failed);
    }

    private static <T> void scanSpec(RegistrySpec<T> spec, ResourceManager resources,
                                     ValidationReport report,
                                     List<DatapackLoadErrors.LoadError> loadErrors, boolean strict,
                                     Map<ResourceLocation, List<Integer>> modifierRawIndexes) {
        FileToIdConverter converter = FileToIdConverter.json(Registries.elementsDirPath(spec.key()));
        Map<ResourceLocation, Resource> files = new TreeMap<>(converter.listMatchingResources(resources));
        int attempted = files.size();
        int succeeded = 0;
        int failed = 0;
        Set<ResourceLocation> seenIds = new HashSet<>();
        Set<ResourceLocation> failedIds = new HashSet<>();
        for (Map.Entry<ResourceLocation, Resource> file : files.entrySet()) {
            ResourceLocation id = converter.fileToId(file.getKey());
            seenIds.add(id);
            String filePath = datapackPath(id, spec.path());
            JsonElement json = null;
            String ioError = null;
            try (Reader reader = file.getValue().openAsReader()) {
                json = JsonParser.parseReader(reader);
            } catch (IOException | RuntimeException e) {
                ioError = describe(e);
            }
            if (json == null) {
                report.record(new DiagnosticIssue(DiagnosticIssue.Severity.ERROR, spec.path(), id, "",
                        DiagnosticIssue.CODE_PARSE_ERROR,
                        "Failed to parse " + filePath + ": " + ioError));
                failed++;
                failedIds.add(id);
                continue;
            }
            for (DiagnosticIssue issue : SchemaValidator.validate(spec.path(), id, json, strict)) {
                report.record(issue);
            }
            PrecheckResult prechecked = precheck(spec.path(), id, json);
            boolean invalidFireRate = false;
            for (DiagnosticIssue issue : prechecked.issues()) {
                report.record(issue);
                if (DiagnosticIssue.CODE_INVALID_FIRE_RATE.equals(issue.code())) {
                    invalidFireRate = true;
                }
            }
            if (!prechecked.retainedModifierRawIndexes().isEmpty()) {
                modifierRawIndexes.put(id, prechecked.retainedModifierRawIndexes());
            }
            DataResult<T> result = spec.codec().parse(JsonOps.INSTANCE, json);
            if (result.error().isPresent()) {
                String message = result.error().get().message();
                if (!invalidFireRate) {
                    report.record(new DiagnosticIssue(DiagnosticIssue.Severity.ERROR, spec.path(), id,
                            inferPointer(message), DiagnosticIssue.CODE_PARSE_ERROR,
                            "Failed to parse " + filePath + ": " + message));
                }
                failed++;
                failedIds.add(id);
            } else if (invalidFireRate) {
                // Defensive: the gun codec rejects invalid fire_rate. Should a
                // future codec regression accept it, the report still treats
                // the definition as rejected and the summary matches.
                failed++;
                failedIds.add(id);
            } else {
                succeeded++;
            }
        }
        for (DatapackLoadErrors.LoadError error : loadErrors) {
            if (!seenIds.contains(error.id())) {
                attempted++;
                failed++;
                report.record(loadErrorIssue(spec.path(), error));
            } else if (!failedIds.contains(error.id())) {
                succeeded--;
                failed++;
                failedIds.add(error.id());
                report.record(loadErrorIssue(spec.path(), error));
            }
        }
        report.recordSourceStats(spec.path(), attempted, succeeded, failed);
    }

    private static DiagnosticIssue loadErrorIssue(String path, DatapackLoadErrors.LoadError error) {
        return new DiagnosticIssue(DiagnosticIssue.Severity.ERROR, path, error.id(),
                inferPointer(error.message()), DiagnosticIssue.CODE_LOAD_ERROR,
                "Failed to load " + error.filePath() + " (" + error.registry() + "): "
                        + error.message());
    }

    private static String datapackPath(ResourceLocation id, String registryPath) {
        return "data/" + id.getNamespace() + "/modularshoot/" + registryPath + "/"
                + id.getPath() + ".json";
    }

    private static String describe(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank()
                ? error.getClass().getSimpleName() : message;
    }

    /**
     * Infers a field pointer from well-known codec error wording when the
     * codec does not expose a structured path.
     *
     * @param message codec or loader error message
     * @return the inferred pointer, or an empty string when unknown
     */
    static String inferPointer(String message) {
        if (message == null) {
            return "";
        }
        if (message.contains("stats.fire_rate")) {
            return "/stats/fire_rate";
        }
        int noKey = message.indexOf("No key ");
        if (noKey >= 0) {
            int start = noKey + "No key ".length();
            int end = start;
            while (end < message.length() && !Character.isWhitespace(message.charAt(end))) {
                end++;
            }
            if (end > start) {
                return "/" + escapeToken(message.substring(start, end));
            }
        }
        int missing = message.indexOf("Missing required field");
        if (missing >= 0) {
            String tail = message.substring(missing);
            int quote = tail.indexOf("'");
            if (quote >= 0) {
                int end = tail.indexOf("'", quote + 1);
                if (end > quote + 1) {
                    return "/" + escapeToken(tail.substring(quote + 1, end));
                }
            }
            quote = tail.indexOf('"');
            if (quote >= 0) {
                int end = tail.indexOf('"', quote + 1);
                if (end > quote + 1) {
                    return "/" + escapeToken(tail.substring(quote + 1, end));
                }
            }
        }
        return "";
    }

    /** Raw-scan diagnostics plus the raw positions retained by tolerant decoding. */
    private record PrecheckResult(List<DiagnosticIssue> issues,
                                  List<Integer> retainedModifierRawIndexes) {
    }

    private static PrecheckResult precheck(String registry, ResourceLocation id, JsonElement json) {
        if (!json.isJsonObject()) {
            return new PrecheckResult(List.of(), List.of());
        }
        JsonObject root = json.getAsJsonObject();
        List<DiagnosticIssue> issues = new ArrayList<>();
        if ("guns".equals(registry)) {
            checkRawFireRate(id, root, issues);
            return new PrecheckResult(List.copyOf(issues), List.of());
        } else if ("plugins".equals(registry)) {
            List<Integer> retained = checkRawPluginModifiers(id, root, issues);
            return new PrecheckResult(List.copyOf(issues), retained);
        }
        return new PrecheckResult(List.of(), List.of());
    }

    private static void checkRawFireRate(ResourceLocation id, JsonObject root,
                                         List<DiagnosticIssue> issues) {
        JsonElement stats = root.get("stats");
        if (stats == null || !stats.isJsonObject()) {
            return;
        }
        for (Map.Entry<String, JsonElement> entry : stats.getAsJsonObject().entrySet()) {
            ResourceLocation attribute = FrameworkIds.tryParse(entry.getKey()).result().orElse(null);
            if (!FIRE_RATE.equals(attribute)) {
                continue;
            }
            Double value = numericValue(entry.getValue());
            if (value != null && !FireRateMath.isValidFireRate(value)) {
                issues.add(new DiagnosticIssue(DiagnosticIssue.Severity.ERROR, "guns", id,
                        "/stats/" + escapeToken(entry.getKey()),
                        DiagnosticIssue.CODE_INVALID_FIRE_RATE,
                        "stats.fire_rate must be a finite positive number, got " + value));
            }
        }
    }

    private static Double numericValue(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = element.getAsJsonPrimitive();
        if (!primitive.isNumber()) {
            if (!primitive.isString()) {
                return null;
            }
            String text = primitive.getAsString();
            if (!"NaN".equals(text) && !"Infinity".equals(text) && !"-Infinity".equals(text)) {
                return null;
            }
        }
        try {
            return primitive.getAsDouble();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Scans plugin modifiers in their original array order and returns the raw
     * indexes whose attribute survives tolerant decoding, in decoded order.
     */
    private static List<Integer> checkRawPluginModifiers(ResourceLocation id, JsonObject root,
                                                         List<DiagnosticIssue> issues) {
        JsonElement modifiersElement = root.get("modifiers");
        if (modifiersElement == null || !modifiersElement.isJsonArray()) {
            return List.of();
        }
        JsonArray modifiers = modifiersElement.getAsJsonArray();
        List<PluginModifier> placeholders = new ArrayList<>();
        IdentityHashMap<PluginModifier, Integer> rawIndexes = new IdentityHashMap<>();
        List<Integer> retainedRawIndexes = new ArrayList<>();
        for (int i = 0; i < modifiers.size(); i++) {
            JsonElement element = modifiers.get(i);
            if (!element.isJsonObject()) {
                continue;
            }
            JsonElement attributeElement = element.getAsJsonObject().get("attribute");
            if (attributeElement == null || !attributeElement.isJsonPrimitive()
                    || !attributeElement.getAsJsonPrimitive().isString()) {
                continue;
            }
            String rawAttribute = attributeElement.getAsString();
            var parsed = PluginModifier.parseAttribute(rawAttribute);
            if (parsed.isEmpty()) {
                issues.add(new DiagnosticIssue(DiagnosticIssue.Severity.WARN, "plugins", id,
                        "/modifiers/" + i + "/attribute",
                        DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE,
                        "Invalid modifier attribute '" + rawAttribute + "' at /modifiers/" + i
                                + "/attribute; this modifier is skipped and the plugin is retained."));
                continue;
            }
            PluginModifier placeholder = new PluginModifier(parsed.get(),
                    PluginModifier.Operation.ADD, 0.0);
            placeholders.add(placeholder);
            rawIndexes.put(placeholder, i);
            retainedRawIndexes.add(i);
        }
        PluginModifierMerger.Result merged = PluginModifierMerger.mergeForInstance(id, placeholders);
        for (PluginModifierMerger.Keyed superseded : merged.superseded()) {
            Integer rawIndex = rawIndexes.get(superseded.modifier());
            if (rawIndex == null) {
                continue;
            }
                issues.add(new DiagnosticIssue(DiagnosticIssue.Severity.WARN, "plugins", id,
                    "/modifiers/" + rawIndex + "/attribute",
                    DiagnosticIssue.CODE_DUPLICATE_MODIFIER,
                    "Modifier at /modifiers/" + rawIndex + "/attribute for attribute '"
                            + superseded.attribute() + "' is superseded by a later declaration "
                            + "with the same (attribute, id); the later declaration takes effect."));
        }
        return List.copyOf(retainedRawIndexes);
    }

    private static String escapeToken(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }

    private static Entries entriesFrom(RegistryAccess access) {
        return new Entries(
                registryEntries(access, ModularShootRegistries.GUNS_KEY),
                registryEntries(access, ModularShootRegistries.PLUGINS_KEY),
                registryEntries(access, ModularShootRegistries.PLUGIN_TYPES_KEY),
                registryEntries(access, ModularShootRegistries.TRAITS_KEY),
                registryEntries(access, ModularShootRegistries.STATES_KEY),
                registryEntries(access, ModularShootRegistries.ATTRIBUTE_META_KEY),
                registryEntries(access, ModularShootRegistries.VARIANTS_KEY),
                registryEntries(access, ModularShootRegistries.GUN_ITEMS_KEY),
                registryEntries(access, ModularShootRegistries.PLUGIN_ITEMS_KEY),
                registryEntries(access, ModularShootRegistries.SHOOTERS_KEY));
    }

    private static <T> Map<ResourceLocation, T> registryEntries(
            RegistryAccess access, ResourceKey<? extends Registry<T>> key) {
        return access.registry(key).map(registry -> {
            Map<ResourceLocation, T> map = new LinkedHashMap<>();
            for (Map.Entry<ResourceKey<T>, T> entry : registry.entrySet()) {
                map.put(entry.getKey().location(), entry.getValue());
            }
            return map;
        }).orElse(Map.of());
    }

    private static Entries entriesFrom(ReloadSharedEntries shared) {
        return new Entries(
                shared.entries(ModularShootRegistries.GUNS_KEY),
                shared.entries(ModularShootRegistries.PLUGINS_KEY),
                shared.entries(ModularShootRegistries.PLUGIN_TYPES_KEY),
                shared.entries(ModularShootRegistries.TRAITS_KEY),
                shared.entries(ModularShootRegistries.STATES_KEY),
                shared.entries(ModularShootRegistries.ATTRIBUTE_META_KEY),
                shared.entries(ModularShootRegistries.VARIANTS_KEY),
                shared.entries(ModularShootRegistries.GUN_ITEMS_KEY),
                shared.entries(ModularShootRegistries.PLUGIN_ITEMS_KEY),
                shared.entries(ModularShootRegistries.SHOOTERS_KEY));
    }

    private static void runCrossChecks(ReloadSharedEntries shared, Entries entries,
                                       ValidationReport report, boolean rawScanned,
                                       Map<ResourceLocation, List<Integer>> modifierRawIndexes) {
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "guns")) {
            GunDatapackLoader.validateGuns(entries.guns());
            CrossReferenceValidator.validateGuns(shared, entries.guns());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "plugins")) {
            Map<ResourceLocation, PluginValidationResult> results =
                    PluginDatapackLoader.validateEntries(entries.plugins());
            for (Map.Entry<ResourceLocation, PluginValidationResult> entry : results.entrySet()) {
                for (String error : entry.getValue().errors()) {
                    DatapackErrorHandler.logParseError(
                            datapackPath(entry.getKey(), "plugins"), error);
                }
                for (String warning : entry.getValue().warnings()) {
                    boolean duplicate = warning.contains("duplicate modifier");
                    if (rawScanned && duplicate) {
                        continue;
                    }
                    String pointer = duplicate ? "/modifiers" : pluginWarningPointer(warning);
                    String code = duplicate
                            ? DiagnosticIssue.CODE_DUPLICATE_MODIFIER
                            : DiagnosticIssue.CODE_REFERENCE_WARNING;
                    report.record(new DiagnosticIssue(DiagnosticIssue.Severity.WARN, "plugins",
                            entry.getKey(), pointer, code, warning));
                }
            }
            CrossReferenceValidator.validatePlugins(shared, entries.plugins(), modifierRawIndexes);
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "plugin_types")) {
            PluginTypeDatapackLoader.validateEntries(entries.pluginTypes());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "traits")) {
            TraitDatapackLoader.validateTraits(entries.traits());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "states")) {
            for (Map.Entry<ResourceLocation, StateDefinition> entry : entries.states().entrySet()) {
                StateDatapackLoader.validateState(entry.getKey(), entry.getValue());
            }
            CrossReferenceValidator.validateStates(shared, entries.states());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "attribute_meta")) {
            AttributeMetaDatapackLoader.validateBindings(entries.attributeMeta());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "variants")) {
            CrossReferenceValidator.validateVariants(shared, entries.variants());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "gun_items")) {
            ItemBindingValidator.validateGunBindings(shared, entries.gunItems());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "plugin_items")) {
            ItemBindingValidator.validatePluginBindings(shared, entries.pluginItems());
        }
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "shooters")) {
            CrossReferenceValidator.validateShooters(shared, entries.shooters());
        }
    }

    private static String pluginWarningPointer(String warning) {
        if (warning.contains("empty 'tags'")) {
            return "/tags";
        }
        return "";
    }
}
