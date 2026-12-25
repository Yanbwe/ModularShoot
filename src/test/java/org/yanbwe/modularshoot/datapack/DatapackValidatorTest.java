package org.yanbwe.modularshoot.datapack;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.Lifecycle;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end raw validation: tolerant decoding, field paths, stats and summaries. */
class DatapackValidatorTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static Resource resource(String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        return new Resource(null, () -> new ByteArrayInputStream(bytes));
    }

    private static ResourceManager manager(Map<String, String> files) {
        Map<ResourceLocation, Resource> resources = new LinkedHashMap<>();
        files.forEach((path, json) -> resources.put(ResourceLocation.parse(path), resource(json)));
        return new ResourceManager() {
            @Override
            public Set<String> getNamespaces() {
                return Set.of("mypack");
            }

            @Override
            public Optional<Resource> getResource(ResourceLocation location) {
                return Optional.ofNullable(resources.get(location));
            }

            @Override
            public List<Resource> getResourceStack(ResourceLocation location) {
                Resource found = resources.get(location);
                return found == null ? List.of() : List.of(found);
            }

            @Override
            public Map<ResourceLocation, Resource> listResources(String path, Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, Resource> result = new LinkedHashMap<>();
                resources.forEach((id, value) -> {
                    if (id.getPath().startsWith(path + "/") && filter.test(id)) {
                        result.put(id, value);
                    }
                });
                return result;
            }

            @Override
            public Map<ResourceLocation, List<Resource>> listResourceStacks(String path, Predicate<ResourceLocation> filter) {
                Map<ResourceLocation, List<Resource>> result = new LinkedHashMap<>();
                listResources(path, filter).forEach((id, value) -> result.put(id, List.of(value)));
                return result;
            }

            @Override
            public Stream<PackResources> listPacks() {
                return Stream.empty();
            }
        };
    }

    @Test
    void rawValidationCollectsAllFieldLevelIssuesAndCounts() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("mypack:modularshoot/guns/valid.json", "{\"texture\":\"m:tex\",\"bogus\":1}");
        files.put("mypack:modularshoot/guns/bad_rate.json",
                "{\"texture\":\"m:tex2\",\"stats\":{\"fire_rate\":0}}");
        files.put("mypack:modularshoot/plugins/tolerant.json", """
                {"item_icon":"m:icon","modifiers":[
                  {"attribute":"bad id","operation":"add","value":1.0},
                  {"attribute":"fire_rate","operation":"add","value":0.1},
                  {"attribute":"modularshoot:fire_rate","operation":"multiply","value":0.2}
                ]}
                """);
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of());

        ValidationReport report = DatapackValidator.validate(manager(files), access, false);

        DiagnosticIssue unknown = report.issues().stream()
                .filter(i -> DiagnosticIssue.CODE_UNKNOWN_FIELD.equals(i.code())).findFirst().orElseThrow();
        assertEquals(DiagnosticIssue.Severity.WARN, unknown.severity());
        assertEquals("guns", unknown.source());
        assertEquals("/bogus", unknown.jsonPointer());

        List<DiagnosticIssue> fireRate = report.issuesWithCode(DiagnosticIssue.CODE_INVALID_FIRE_RATE);
        assertEquals(1, fireRate.size());
        assertEquals(DiagnosticIssue.Severity.ERROR, fireRate.get(0).severity());
        assertEquals(ResourceLocation.parse("mypack:bad_rate"), fireRate.get(0).id());
        assertEquals("/stats/fire_rate", fireRate.get(0).jsonPointer());
        assertTrue(report.issuesWithCode(DiagnosticIssue.CODE_PARSE_ERROR).isEmpty(),
                "invalid fire_rate is reported once under its specific code, not duplicated as parse_error");

        List<DiagnosticIssue> invalidModifier = report.issuesWithCode(
                DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE);
        assertEquals(1, invalidModifier.size());
        assertEquals(DiagnosticIssue.Severity.WARN, invalidModifier.get(0).severity());
        assertEquals("/modifiers/0/attribute", invalidModifier.get(0).jsonPointer());
        List<DiagnosticIssue> duplicates = report.issuesWithCode(DiagnosticIssue.CODE_DUPLICATE_MODIFIER);
        assertEquals(1, duplicates.size());
        assertEquals(DiagnosticIssue.Severity.WARN, duplicates.get(0).severity());
        assertEquals("/modifiers/1/attribute", duplicates.get(0).jsonPointer());
        assertTrue(duplicates.get(0).message().contains("modularshoot:fire_rate"));

        ValidationReport.SourceStats gunStats = report.statsFor("guns").orElseThrow();
        assertEquals(2, gunStats.attempted());
        assertEquals(1, gunStats.succeeded());
        assertEquals(1, gunStats.failed());
        ValidationReport.SourceStats pluginStats = report.statsFor("plugins").orElseThrow();
        assertEquals(1, pluginStats.attempted());
        assertEquals(1, pluginStats.succeeded());
        assertEquals(0, pluginStats.failed());

        List<DatapackLoadSummary> summaries = DatapackLoadSummary.fromReport(report);
        assertEquals(10, summaries.size(), "all ten registries are always summarised");
        assertEquals("gun definitions", summaries.get(0).registryName());
        assertEquals(2, summaries.get(0).totalAttempted());
        assertEquals(1, summaries.get(0).succeeded());
        assertEquals(1, summaries.get(0).failed());
        assertEquals(1, summaries.get(0).warnings());
        assertEquals("Loaded 1 gun definitions, 1 failed, 1 warnings", summaries.get(0).formatSummary());
        assertEquals("plugin definitions", summaries.get(1).registryName());
        assertEquals(2, summaries.get(1).warnings());
        assertTrue(DatapackLoadSummary.formatAllSummaries(summaries)
                .contains("Loaded 1 plugin definitions, 2 warnings"));
    }

    @Test
    void loaderErrorsWithoutMatchingFileStillCountAsFailed() {
        DatapackLoadErrors.LoadError error = new DatapackLoadErrors.LoadError(
                ResourceLocation.parse("modularshoot:guns"),
                ResourceLocation.parse("mypack:ghost"),
                "IllegalStateException: stats.fire_rate must be a finite positive number, got 0.0");
        ValidationReport report = DatapackValidator.validate(ResourceManager.Empty.INSTANCE,
                new RegistryAccess.ImmutableRegistryAccess(List.of()), false, List.of(error));
        ValidationReport.SourceStats stats = report.statsFor("guns").orElseThrow();
        assertEquals(1, stats.attempted());
        assertEquals(0, stats.succeeded());
        assertEquals(1, stats.failed());
        DiagnosticIssue issue = report.issuesWithCode(DiagnosticIssue.CODE_LOAD_ERROR).get(0);
        assertEquals(DiagnosticIssue.Severity.ERROR, issue.severity());
        assertEquals("/stats/fire_rate", issue.jsonPointer());
        assertTrue(issue.message().contains("data/mypack/modularshoot/guns/ghost.json"));
    }

    @Test
    void malformedJsonIsReportedWithFileLocationAndSiblingStillLoads() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("mypack:modularshoot/guns/broken.json", "{not valid json");
        files.put("mypack:modularshoot/guns/ok.json", "{\"texture\":\"m:tex\"}");
        ValidationReport report = DatapackValidator.validate(manager(files),
                new RegistryAccess.ImmutableRegistryAccess(List.of()), false);
        DiagnosticIssue error = report.issuesWithCode(DiagnosticIssue.CODE_PARSE_ERROR).get(0);
        assertEquals(DiagnosticIssue.Severity.ERROR, error.severity());
        assertNotNull(error.message());
        assertTrue(error.message().contains("data/mypack/modularshoot/guns/broken.json"));
        ValidationReport.SourceStats stats = report.statsFor("guns").orElseThrow();
        assertEquals(2, stats.attempted());
        assertEquals(1, stats.succeeded());
        assertEquals(1, stats.failed());
    }

    @Test
    void mixedDatapackReportsValidGunBrokenSyntaxAndMissingFieldPlugin() {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("mypack:modularshoot/guns/good.json", "{\"texture\":\"m:tex\"}");
        files.put("mypack:modularshoot/guns/syntax_broken.json", "{not valid json");
        files.put("mypack:modularshoot/plugins/missing_icon.json", "{\"priority\":5}");
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of());

        ValidationReport report = DatapackValidator.validate(manager(files), access, false);

        ValidationReport.SourceStats gunStats = report.statsFor("guns").orElseThrow();
        assertEquals(2, gunStats.attempted());
        assertEquals(1, gunStats.succeeded(), "the well-formed sibling gun still validates");
        assertEquals(1, gunStats.failed());
        ValidationReport.SourceStats pluginStats = report.statsFor("plugins").orElseThrow();
        assertEquals(1, pluginStats.attempted());
        assertEquals(0, pluginStats.succeeded());
        assertEquals(1, pluginStats.failed());

        List<DiagnosticIssue> parseErrors = report.issuesWithCode(DiagnosticIssue.CODE_PARSE_ERROR);
        assertEquals(2, parseErrors.size(), "both the syntax error and the missing field are reported");
        DiagnosticIssue syntax = parseErrors.stream().filter(i -> "guns".equals(i.source())).findFirst().orElseThrow();
        assertEquals(DiagnosticIssue.Severity.ERROR, syntax.severity());
        assertEquals(ResourceLocation.parse("mypack:syntax_broken"), syntax.id());
        assertTrue(syntax.message().contains("data/mypack/modularshoot/guns/syntax_broken.json"));
        DiagnosticIssue missingField = parseErrors.stream().filter(i -> "plugins".equals(i.source()))
                .findFirst().orElseThrow();
        assertEquals(DiagnosticIssue.Severity.ERROR, missingField.severity());
        assertEquals(ResourceLocation.parse("mypack:missing_icon"), missingField.id());
        assertEquals("/item_icon", missingField.jsonPointer(), missingField.message());
        assertTrue(missingField.message().contains("data/mypack/modularshoot/plugins/missing_icon.json"));

        List<DatapackLoadSummary> summaries = DatapackLoadSummary.fromReport(report);
        assertEquals(10, summaries.size());
        assertEquals(2, summaries.get(0).totalAttempted());
        assertEquals(1, summaries.get(0).succeeded());
        assertEquals(1, summaries.get(0).failed());
        assertEquals(1, summaries.get(1).totalAttempted());
        assertEquals(0, summaries.get(1).succeeded());
        assertEquals(1, summaries.get(1).failed());
    }

    private static final String TOLERANT_DUPLICATE_PLUGIN_JSON = """
            {"item_icon":"m:icon","modifiers":[
              {"attribute":"bad id","operation":"add","value":1.0},
              {"attribute":"mypack:not_registered","operation":"add","value":0.1},
              {"attribute":"mypack:not_registered","operation":"multiply","value":0.2}
            ]}
            """;

    private static RegistryAccess registryWithTolerantDuplicatePlugin() {
        PluginDefinition plugin = PluginDefinition.CODEC.parse(JsonOps.INSTANCE,
                        JsonParser.parseString(TOLERANT_DUPLICATE_PLUGIN_JSON))
                .getOrThrow(message -> new AssertionError(message));
        assertEquals(2, plugin.modifiers().size(), "the tolerant decoder drops only the illegal entry");
        MappedRegistry<PluginDefinition> registry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(registry, ResourceLocation.parse("mypack:tolerant"), plugin);
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    @Test
    void rawModifierWarningsUseOriginalIndexesAfterIllegalEntry() {
        ValidationReport report = DatapackValidator.validate(
                manager(Map.of("mypack:modularshoot/plugins/tolerant.json",
                        TOLERANT_DUPLICATE_PLUGIN_JSON)),
                registryWithTolerantDuplicatePlugin(), false);

        List<DiagnosticIssue> invalid = report.issuesWithCode(
                DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE);
        assertEquals(1, invalid.size());
        assertEquals("/modifiers/0/attribute", invalid.get(0).jsonPointer());

        List<DiagnosticIssue> duplicates = report.issuesWithCode(
                DiagnosticIssue.CODE_DUPLICATE_MODIFIER);
        assertEquals(1, duplicates.size(), "the raw precheck is the only duplicate diagnostic");
        assertEquals("/modifiers/1/attribute", duplicates.get(0).jsonPointer());
        assertTrue(duplicates.get(0).message().contains("mypack:not_registered"));

        List<DiagnosticIssue> references = report.issues().stream()
                .filter(i -> "plugins".equals(i.source()))
                .filter(i -> DiagnosticIssue.CODE_REFERENCE_WARNING.equals(i.code()))
                .filter(i -> i.message().contains("modifier attribute 'mypack:not_registered'"))
                .toList();
        assertEquals(List.of("/modifiers/1/attribute", "/modifiers/2/attribute"),
                references.stream().map(DiagnosticIssue::jsonPointer).toList(),
                "unregistered attribute warnings must point at raw positions, not decoded 0/1");
        assertTrue(references.stream().allMatch(i -> i.severity() == DiagnosticIssue.Severity.WARN));
    }

    @Test
    void headlessDuplicateAndReferenceWarningsDoNotClaimDecodedIndexes() {
        RegistryAccess access = registryWithTolerantDuplicatePlugin();

        ValidationReport report = DatapackValidator.validateWithoutResources(
                new ReloadSharedEntries(access), access, false, List.of());

        List<DiagnosticIssue> duplicates = report.issuesWithCode(
                DiagnosticIssue.CODE_DUPLICATE_MODIFIER);
        assertEquals(1, duplicates.size());
        assertEquals("/modifiers", duplicates.get(0).jsonPointer(),
                "without raw files the decoded position is unknown, so no numeric index is claimed");
        assertTrue(duplicates.get(0).message().contains("mypack:not_registered"));
        List<DiagnosticIssue> references = report.issuesWithCode(
                        DiagnosticIssue.CODE_REFERENCE_WARNING).stream()
                .filter(i -> i.message().contains("modifier attribute 'mypack:not_registered'"))
                .toList();
        assertEquals(1, references.size(),
                "identical list-level warnings collapse in the report set");
        assertTrue(references.stream().allMatch(i -> "/modifiers".equals(i.jsonPointer())),
                "headless reference warnings are list-level: " + references);
        assertTrue(report.issues().stream().noneMatch(i -> i.jsonPointer().matches("/modifiers/\\d+/attribute")),
                "no diagnostic may present the shifted decoded index as a raw pointer");
    }

    @Test
    void loaderConsistencyWarningsCarryFieldPointersInValidationReport() {
        ResourceLocation textureGunId = ResourceLocation.parse("mypack:bad_texture");
        GunDefinition textureGun = new GunDefinition(Optional.empty(), null, Optional.empty(),
                ShootTextureMode.PER_SHOT, TextureScaleMode.AUTO, Map.of(), Map.of(), Map.of(),
                Map.of(), Optional.empty(), Map.of(), Map.of(), Optional.empty());
        ResourceLocation fieldsGunId = ResourceLocation.parse("mypack:bad_fields");
        ResourceLocation texture = ResourceLocation.parse("m:texture");
        GunDefinition fieldsGun = new GunDefinition(Optional.empty(), texture, Optional.of(texture),
                ShootTextureMode.PER_SHOT, TextureScaleMode.AUTO,
                Map.of(ResourceLocation.parse("mypack:nonfinite"), Double.NaN), Map.of(),
                Map.of(ResourceLocation.parse("mypack:negative"), -1),
                Map.of("", ResourceLocation.parse("m:sound")),
                Optional.of(new BulletStyle(Optional.empty(), List.of())),
                Map.of(), Map.of(), Optional.empty());
        MappedRegistry<GunDefinition> guns = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        Registry.register(guns, textureGunId, textureGun);
        Registry.register(guns, fieldsGunId, fieldsGun);

        ResourceLocation metaId = ResourceLocation.parse("mypack:unbound_meta");
        MappedRegistry<AttributeMeta> metas = new MappedRegistry<>(
                ModularShootRegistries.ATTRIBUTE_META_KEY, Lifecycle.stable());
        Registry.register(metas, metaId,
                AttributeMeta.of(ResourceLocation.parse("mypack:missing_attribute"), 1.0));

        ResourceLocation typeId = ResourceLocation.parse("mypack:empty_type");
        MappedRegistry<PluginTypeDefinition> types = new MappedRegistry<>(
                ModularShootRegistries.PLUGIN_TYPES_KEY, Lifecycle.stable());
        Registry.register(types, typeId,
                new PluginTypeDefinition(List.of(), 0, Optional.empty(), Optional.empty()));

        ResourceLocation traitId = ResourceLocation.parse("mypack:bad_trait");
        MappedRegistry<Trait> traits = new MappedRegistry<>(
                ModularShootRegistries.TRAITS_KEY, Lifecycle.stable());
        Registry.register(traits, traitId, new Trait(false, "", Optional.of(" "),
                Optional.of("not-a-color"), Optional.of(" "), false, 1001, List.of()));

        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(
                List.of(guns, metas, types, traits));
        ValidationReport report = DatapackValidator.validateWithoutResources(
                new ReloadSharedEntries(access), access, false, List.of());

        for (String pointer : List.of("/texture", "/shoot_texture", "/stats", "/slots",
                "/sounds", "/bullet_style")) {
            DiagnosticIssue issue = assertReferenceWarning(report,
                    "guns", "/texture".equals(pointer) ? textureGunId : fieldsGunId, pointer);
            assertFalse(issue.message().isBlank());
        }
        assertReferenceWarning(report, "attribute_meta", metaId, "/binds");
        assertReferenceWarning(report, "plugin_types", typeId, "/tags");
        for (String pointer : List.of("/color", "/name", "/brief", "/priority")) {
            assertReferenceWarning(report, "traits", traitId, pointer);
        }
    }

    private static DiagnosticIssue assertReferenceWarning(ValidationReport report, String source,
                                                         ResourceLocation id, String pointer) {
        List<DiagnosticIssue> matching = report.issues().stream()
                .filter(i -> DiagnosticIssue.CODE_REFERENCE_WARNING.equals(i.code()))
                .filter(i -> source.equals(i.source()) && id.equals(i.id())
                        && pointer.equals(i.jsonPointer()))
                .toList();
        assertFalse(matching.isEmpty(), "missing reference warning " + source + " " + id
                + " at " + pointer + " in " + report.issues());
        DiagnosticIssue issue = matching.get(0);
        assertEquals(DiagnosticIssue.Severity.WARN, issue.severity());
        assertFalse(issue.jsonPointer().isEmpty());
        return issue;
    }
}
