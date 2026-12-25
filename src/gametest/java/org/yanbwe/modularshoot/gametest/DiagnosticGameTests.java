package org.yanbwe.modularshoot.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackLocationInfo;
import net.minecraft.server.packs.PackSelectionConfig;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.server.packs.repository.RepositorySource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.registries.DataPackRegistriesHooks;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.datapack.DatapackLoadErrors;
import org.yanbwe.modularshoot.datapack.DatapackLoadSummary;
import org.yanbwe.modularshoot.datapack.DatapackValidator;
import org.yanbwe.modularshoot.datapack.DiagnosticIssue;
import org.yanbwe.modularshoot.datapack.GunDatapackLoader;
import org.yanbwe.modularshoot.datapack.SchemaValidator;
import org.yanbwe.modularshoot.datapack.ValidationReport;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;

/** Server-side checks for the WP-04 diagnostic entry points. */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class DiagnosticGameTests {

    @GameTest(template = "empty")
    public void commandTreeExposesValidateAndRootHelp(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        CommandDispatcher<CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        var root = dispatcher.getRoot().getChild("modularshoot");
        helper.assertTrue(root != null, "/modularshoot should be registered");
        helper.assertTrue(root.getChild("validate") != null,
                "/modularshoot validate should be registered");
        helper.assertTrue(root.getCommand() != null,
                "/modularshoot without arguments should execute root help");
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void frameworkErrorsAreFilteredWhileVanillaErrorsRemain(GameTestHelper helper) {
        ResourceKey<?> brokenGun = ResourceKey.create(ModularShootRegistries.GUNS_KEY,
                ResourceLocation.parse("modularshoot:gametest_broken_gun"));
        ResourceKey<?> vanillaItem = ResourceKey.create(Registries.ITEM,
                ResourceLocation.parse("modularshoot:gametest_broken_item"));
        Map<ResourceKey<?>, Exception> errors = new LinkedHashMap<>();
        errors.put(brokenGun, new IllegalStateException("bad gun"));
        errors.put(vanillaItem, new IllegalStateException("bad item"));
        try {
            var removed = DatapackLoadErrors.filter(errors);
            helper.assertTrue(removed.size() == 1, "one framework error should be absorbed");
            helper.assertTrue(removed.get(0).filePath().endsWith(
                    "/modularshoot/guns/gametest_broken_gun.json"), "file path should be reported");
            helper.assertTrue(errors.containsKey(vanillaItem), "vanilla error must remain fatal");
            helper.assertTrue(!errors.containsKey(brokenGun), "framework error must be removed");
        } finally {
            DatapackLoadErrors.clear();
        }
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void diagnosticFormatIncludesPointerAndCode(GameTestHelper helper) {
        DiagnosticIssue issue = new DiagnosticIssue(DiagnosticIssue.Severity.WARN,
                "plugins", ResourceLocation.parse("mypack:p"), "/modifiers/0/attribute",
                DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE, "bad attribute");
        String line = issue.format();
        helper.assertTrue(line.contains("plugins 'mypack:p'"), "source and id should appear: " + line);
        helper.assertTrue(line.contains("at /modifiers/0/attribute"), "pointer should appear: " + line);
        helper.assertTrue(line.contains("invalid_modifier_attribute"), "code should appear: " + line);
        helper.succeed();
    }

    private static final String TEST_PACK_ID = "modularshoot_gametest_diagnostics";
    private static final String TEST_NAMESPACE = "mtest";
    private static final String GOOD_GUN_FILE = "data/mtest/modularshoot/guns/gametest_good_gun.json";
    private static final String SYNTAX_GUN_FILE = "data/mtest/modularshoot/guns/gametest_syntax_broken.json";
    private static final String PROBE_GUN_FILE = "data/mtest/modularshoot/guns/gametest_probe_unknown.json";
    private static final String MISSING_PLUGIN_FILE = "data/mtest/modularshoot/plugins/gametest_missing_icon.json";
    private static final String RELOAD_GOOD_GUN_FILE = "data/mtest/modularshoot/guns/gametest_reload_good_gun.json";
    private static final String RELOAD_BAD_GUN_FILE = "data/mtest/modularshoot/guns/gametest_reload_syntax_broken.json";
    private static final String GUN_TEXTURE = "mtest:textures/gun/gametest_diagnostic.png";

    /**
     * Exercises the real registry loader and {@code /reload} with a temporary
     * server data pack, then checks the captured {@code /modularshoot validate}
     * feedback for clean, broken and strict-data states. The synthetic pack and
     * the strict-data override are always removed in {@code finally}; the
     * original pack selection is reloaded before the test succeeds.
     */
    @GameTest(template = "empty", batch = "modularshoot_datapack_diagnostics", timeoutTicks = 400)
    public void realReloadAndValidateReportBadDataWithoutMutatingValidState(GameTestHelper helper)
            throws Exception {
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel level = helper.getLevel();
        helper.assertTrue(server != null, "GameTest server should be available");
        PackRepository repository = server.getPackRepository();
        List<String> originalSelected = List.copyOf(repository.getSelectedIds());
        boolean originalStrict = SchemaValidator.isStrictDataEnabled();
        setStrictData(false);

        Path packDir = Files.createTempDirectory("modularshoot-diagnostic-pack-");
        DiagnosticPackSource source = null;
        ValidationReport baseline = null;
        try {
            baseline = DatapackValidator.validate(
                    server.getResourceManager(), liveRegistryAccess(server), false);
            helper.assertTrue(baseline.issues().isEmpty(),
                    "shipped datapacks should validate cleanly before injection: " + baseline.issues());
            ValidationReport.SourceStats baselineGuns = baseline.statsFor("guns").orElseThrow();
            ValidationReport.SourceStats baselinePlugins = baseline.statsFor("plugins").orElseThrow();

            // Clean command path: ten summaries, aggregate entry count and no
            // registry or world mutation.
            Map<String, String> registriesBefore = frameworkRegistryFingerprint(server);
            BlockPos probePos = helper.absolutePos(BlockPos.ZERO);
            BlockState blockBefore = level.getBlockState(probePos);
            RecordingCommandSource cleanSink = new RecordingCommandSource();
            int cleanResult = runValidateCommand(server, level, cleanSink);
            String cleanOutput = String.join("\n", cleanSink.messages);
            helper.assertTrue(cleanResult == 1, "clean validate should return 1: " + cleanSink.messages);
            assertTenSummaries(helper, cleanOutput, baseline);
            int baselineEntries = baseline.sourceStats().values().stream()
                    .mapToInt(ValidationReport.SourceStats::attempted).sum();
            helper.assertTrue(cleanOutput.contains("Validated 10 registries, " + baselineEntries
                            + " entries: no issues found."),
                    "clean validate should print registry and entry counts: " + cleanOutput);
            helper.assertTrue(frameworkRegistryFingerprint(server).equals(registriesBefore),
                    "validate must not modify framework registries");
            helper.assertTrue(level.getBlockState(probePos) == blockBefore,
                    "validate must not modify the world");

            // First activation goes through the real registry loader with the
            // same path as a server start.
            writeDiagnosticPack(packDir, false);
            source = new DiagnosticPackSource(packDir);
            repository.addPackFinder(source);
            repository.reload();
            List<String> withPack = new ArrayList<>(originalSelected);
            withPack.add(TEST_PACK_ID);
            helper.assertTrue(repository.getAvailableIds().contains(TEST_PACK_ID),
                    "synthetic pack should be discovered: " + repository.getAvailableIds());
            Object resourcesBeforeReload = server.getServerResources();
            CompletableFuture<Void> initialReload = server.reloadResources(withPack);
            helper.assertTrue(initialReload.isDone(),
                    "server-thread reloadResources should complete before returning");
            initialReload.join();
            helper.assertTrue(resourcesBeforeReload != server.getServerResources(),
                    "reload should install a refreshed ReloadableServerResources");
            helper.assertTrue(server.getResourceManager()
                            == server.getServerResources().resourceManager(),
                    "the reloaded resource manager should be the live resource manager");

            ResourceLocation goodId = testId("gametest_good_gun");
            ResourceLocation syntaxId = testId("gametest_syntax_broken");
            ResourceLocation probeId = testId("gametest_probe_unknown");
            ResourceLocation missingPluginId = testId("gametest_missing_icon");

            // NeoForge 21.1.233 does not rerun modded datapack registries on
            // /reload. Exercise the real public RegistryDataLoader against the
            // refreshed resources; this is the same loader used at world start.
            LoadedRegistryView initialLoaded = loadRegistryThroughRealLoader(server);
            Registry<GunDefinition> guns = initialLoaded.access()
                    .registryOrThrow(ModularShootRegistries.GUNS_KEY);
            GunDefinition goodGun = guns.get(goodId);
            helper.assertTrue(goodGun != null, "valid gun must survive a mixed broken load; lookup="
                    + goodId + ", registered=" + guns.keySet().stream()
                            .map(ResourceLocation::toString).sorted().toList());
            helper.assertTrue(GUN_TEXTURE.equals(goodGun.texture().toString()),
                    "valid gun texture should be decoded: " + goodGun);
            helper.assertTrue(GunDatapackLoader.validateGun(goodId, goodGun).valid(),
                    "valid gun should pass loader consistency checks");
            helper.assertTrue(guns.containsKey(probeId), "probe gun should be registered");
            helper.assertFalse(guns.containsKey(syntaxId), "syntax-broken gun must not be registered");
            helper.assertFalse(initialLoaded.access()
                            .registryOrThrow(ModularShootRegistries.PLUGINS_KEY)
                            .containsKey(missingPluginId),
                    "missing-field plugin must not be registered");
            helper.assertTrue(initialLoaded.errors().size() == 2,
                    "real registry loader should capture both rejected entries: "
                            + initialLoaded.errors());
            assertLoaderRejected(helper, initialLoaded.errors(), "guns", syntaxId,
                    SYNTAX_GUN_FILE, "end of input at line 1");
            assertLoaderRejected(helper, initialLoaded.errors(), "plugins", missingPluginId,
                    MISSING_PLUGIN_FILE, "item_icon");

            ValidationReport loaded = DatapackValidator.validate(
                    server.getResourceManager(), initialLoaded.access(), false,
                    initialLoaded.errors());
            assertMixedLoadReport(helper, loaded, baseline, false);
            assertGlobalReloadReport(helper, baseline, 1);
            RecordingCommandSource problemSink = new RecordingCommandSource();
            int problemResult = runValidateCommand(server, level, problemSink);
            String problemOutput = String.join("\n", problemSink.messages);
            helper.assertTrue(problemResult == 1,
                    "validate should still render a report with bad data: " + problemSink.messages);
            assertTenSummaries(helper, problemOutput, loaded);
            helper.assertTrue(problemOutput.contains("Loaded "
                            + (baselineGuns.succeeded() + 2) + " gun definitions, 1 failed"),
                    "Loaded must count accepted guns only, with the rejected file listed separately: "
                            + problemOutput);
            helper.assertTrue(problemOutput.contains("Loaded " + baselinePlugins.succeeded()
                            + " plugin definitions, 1 failed"),
                    "plugin summary should count only the accepted entries: " + problemOutput);
            helper.assertTrue(problemOutput.contains("at /probe_unknown_field")
                            && problemOutput.contains("(unknown_field)"),
                    "problem output should include the unknown-field pointer and code: " + problemOutput);
            helper.assertTrue(problemOutput.contains("at /item_icon")
                            && problemOutput.contains("(parse_error)"),
                    "problem output should include the missing-field pointer and code: " + problemOutput);
            helper.assertTrue(problemOutput.contains("[WARN] guns 'mtest:gametest_probe_unknown'"),
                    "unknown fields are warnings outside strict mode: " + problemOutput);
            helper.assertTrue(problemOutput.contains(SYNTAX_GUN_FILE),
                    "problem output should name the broken source file: " + problemOutput);

            // strict_data=true promotes the same unknown field to ERROR in both
            // the validator report and the command output.
            setStrictData(true);
            try {
                helper.assertTrue(SchemaValidator.isStrictDataEnabled(),
                        "strict_data reflection toggle should be visible to the validator");
                Map<String, String> strictRegistriesBefore = frameworkRegistryFingerprint(server);
                BlockState strictBlockBefore = level.getBlockState(probePos);
                ValidationReport strictReport = DatapackValidator.validate(
                        server.getResourceManager(), initialLoaded.access());
                DiagnosticIssue strictProbe = findIssue(strictReport, "guns", probeId,
                        DiagnosticIssue.CODE_UNKNOWN_FIELD);
                helper.assertTrue(strictProbe.severity() == DiagnosticIssue.Severity.ERROR,
                        "strict unknown_field should be ERROR in the report: " + strictProbe);
                helper.assertTrue("/probe_unknown_field".equals(strictProbe.jsonPointer()),
                        "strict unknown_field should keep its field pointer: " + strictProbe);
                helper.assertTrue(strictProbe.message().contains("strict_data"),
                        "strict diagnostic should explain the strict_data origin: " + strictProbe);
                helper.assertTrue(initialLoaded.access()
                                .registryOrThrow(ModularShootRegistries.GUNS_KEY).containsKey(probeId),
                        "strict mode diagnoses unknown fields without rejecting the entry");
                RecordingCommandSource strictSink = new RecordingCommandSource();
                int strictResult = runValidateCommand(server, level, strictSink);
                String strictOutput = String.join("\n", strictSink.messages);
                helper.assertTrue(strictResult == 1,
                        "strict validate should still return 1: " + strictSink.messages);
                assertTenSummaries(helper, strictOutput, strictReport);
                helper.assertTrue(strictOutput.contains(
                                "[ERROR] guns 'mtest:gametest_probe_unknown' at /probe_unknown_field (unknown_field)"),
                        "strict validate should print unknown_field as ERROR with its pointer: " + strictOutput);
                helper.assertTrue(strictOutput.contains("(strict_data)"),
                        "strict validate output should include the strict_data reason: " + strictOutput);
                helper.assertTrue(frameworkRegistryFingerprint(server).equals(strictRegistriesBefore),
                        "strict validate must not modify framework registries");
                helper.assertTrue(level.getBlockState(probePos) == strictBlockBefore,
                        "strict validate must not modify the world");
            } finally {
                setStrictData(false);
            }

            // Change the temporary pack and run the real /reload command. The
            // refreshed resources and diagnostics must include the new files.
            // NeoForge keeps the startup registry holders, so the new entries
            // are loaded through the real RegistryDataLoader below.
            writeDiagnosticFile(packDir, RELOAD_GOOD_GUN_FILE,
                    "{\"name\":\"Reloaded Good Gun\",\"texture\":\""
                            + GUN_TEXTURE + "\"}");
            writeDiagnosticFile(packDir, RELOAD_BAD_GUN_FILE, "{\"texture\": ");
            RecordingCommandSource reloadSink = new RecordingCommandSource();
            executeCommand(server, level, reloadSink, "reload");
            helper.assertFalse(reloadSink.messages.isEmpty(), "expected /reload command feedback");
            helper.assertTrue(reloadSink.messages.stream().noneMatch(message ->
                            message.contains("commands.reload.failure")
                                    || message.contains("Failed to reload")),
                    "/reload must not report failure: " + reloadSink.messages);

            ResourceLocation reloadGoodId = testId("gametest_reload_good_gun");
            ResourceLocation reloadBadId = testId("gametest_reload_syntax_broken");
            LoadedRegistryView reloadedLoaded = loadRegistryThroughRealLoader(server);
            Registry<GunDefinition> reloadedGuns = reloadedLoaded.access()
                    .registryOrThrow(ModularShootRegistries.GUNS_KEY);
            GunDefinition reloadedGood = reloadedGuns.get(reloadGoodId);
            helper.assertTrue(reloadedGood != null,
                    "real loader should discover the new valid gun after /reload");
            helper.assertTrue(GUN_TEXTURE.equals(reloadedGood.texture().toString()),
                    "new gun texture should be decoded after /reload: " + reloadedGood);
            helper.assertTrue(GunDatapackLoader.validateGun(reloadGoodId, reloadedGood).valid(),
                    "new gun should be usable after /reload");
            helper.assertTrue(reloadedGuns.containsKey(goodId),
                    "/reload should keep the previously valid synthetic gun");
            helper.assertFalse(reloadedGuns.containsKey(reloadBadId),
                    "new syntax-broken gun must not be registered after /reload");
            helper.assertFalse(reloadedGuns.containsKey(syntaxId),
                    "original syntax-broken gun must stay unregistered after /reload");
            helper.assertFalse(reloadedLoaded.access()
                            .registryOrThrow(ModularShootRegistries.PLUGINS_KEY)
                            .containsKey(missingPluginId),
                    "missing-field plugin must stay unregistered after /reload");
            helper.assertTrue(reloadedLoaded.errors().size() == 3,
                    "real loader should capture every rejected entry after /reload: "
                            + reloadedLoaded.errors());
            assertLoaderRejected(helper, reloadedLoaded.errors(), "guns", reloadBadId,
                    RELOAD_BAD_GUN_FILE, "end of input at line 1");
            assertLoaderRejected(helper, reloadedLoaded.errors(), "guns", syntaxId,
                    SYNTAX_GUN_FILE, "end of input at line 1");
            assertLoaderRejected(helper, reloadedLoaded.errors(), "plugins", missingPluginId,
                    MISSING_PLUGIN_FILE, "item_icon");

            ValidationReport afterReload = DatapackValidator.validate(
                    server.getResourceManager(), reloadedLoaded.access(), false,
                    reloadedLoaded.errors());
            assertMixedLoadReport(helper, afterReload, baseline, true);
            assertGlobalReloadReport(helper, baseline, 2);
            RecordingCommandSource afterReloadSink = new RecordingCommandSource();
            int afterReloadResult = runValidateCommand(server, level, afterReloadSink);
            String afterReloadOutput = String.join("\n", afterReloadSink.messages);
            helper.assertTrue(afterReloadResult == 1,
                    "validate after /reload should return 1: " + afterReloadSink.messages);
            assertTenSummaries(helper, afterReloadOutput, afterReload);
            helper.assertTrue(afterReloadOutput.contains("Loaded "
                            + (baselineGuns.succeeded() + 3) + " gun definitions, "
                            + (baselineGuns.failed() + 2) + " failed"),
                    "post-reload summary should count accepted and rejected guns: " + afterReloadOutput);
            helper.assertTrue(afterReloadOutput.contains(
                            "[ERROR] guns 'mtest:gametest_reload_syntax_broken'"),
                    "post-reload validate should list the new broken gun: " + afterReloadOutput);
            helper.assertTrue(afterReloadOutput.contains(RELOAD_BAD_GUN_FILE),
                    "post-reload validate should include the new broken file path: " + afterReloadOutput);
            helper.assertTrue(afterReloadOutput.contains("at /probe_unknown_field"),
                    "post-reload validate should still include field-level diagnostics: "
                            + afterReloadOutput);
        } finally {
            try {
                setStrictData(originalStrict);
            } finally {
                if (source != null) {
                    source.close();
                } else {
                    deleteRecursively(packDir);
                }
                repository.reload();
                repository.setSelected(originalSelected);
                CompletableFuture<Void> restored = server.reloadResources(originalSelected);
                if (!restored.isDone()) {
                    throw new IllegalStateException("cleanup reload did not complete on the server thread");
                }
                restored.join();
            }
        }

        ValidationReport restored = DatapackValidator.validate(
                server.getResourceManager(), liveRegistryAccess(server), false);
        helper.assertTrue(restored.issues().equals(baseline.issues()),
                "cleanup should restore the shipped diagnostics: " + restored.issues());
        helper.assertTrue(restored.sourceStats().equals(baseline.sourceStats()),
                "cleanup should restore the shipped registry counts");
        helper.assertTrue(restored.statsFor("guns").orElseThrow()
                        .equals(baseline.statsFor("guns").orElseThrow()),
                "cleanup should restore the shipped gun counts");
        helper.assertTrue(ValidationReport.global().issues().stream().noneMatch(issue ->
                        TEST_NAMESPACE.equals(issue.id().getNamespace())),
                "cleanup should remove every synthetic diagnostic from the global report");
        helper.assertTrue(liveRegistryAccess(server).registryOrThrow(ModularShootRegistries.GUNS_KEY)
                        .entrySet().stream().noneMatch(entry ->
                                TEST_NAMESPACE.equals(entry.getKey().location().getNamespace())),
                "cleanup should remove every synthetic gun from the live registry");
        helper.succeed();
    }

    private static void assertMixedLoadReport(GameTestHelper helper, ValidationReport report,
                                               ValidationReport baseline, boolean afterReload) {
        ValidationReport.SourceStats baselineGuns = baseline.statsFor("guns").orElseThrow();
        ValidationReport.SourceStats baselinePlugins = baseline.statsFor("plugins").orElseThrow();
        ValidationReport.SourceStats gunStats = report.statsFor("guns").orElseThrow();
        ValidationReport.SourceStats pluginStats = report.statsFor("plugins").orElseThrow();
        int extraGuns = afterReload ? 3 : 2;
        int extraFailures = afterReload ? 2 : 1;
        helper.assertTrue(gunStats.failed() == baselineGuns.failed() + extraFailures,
                "expected " + extraFailures + " extra rejected guns, got " + gunStats);
        helper.assertTrue(gunStats.succeeded() == baselineGuns.succeeded() + extraGuns,
                "expected " + extraGuns + " accepted synthetic guns, got " + gunStats);
        helper.assertTrue(pluginStats.failed() == baselinePlugins.failed() + 1,
                "expected one rejected plugin, got " + pluginStats);
        helper.assertTrue(pluginStats.succeeded() == baselinePlugins.succeeded(),
                "the rejected plugin must not be counted as accepted: " + pluginStats);

        ResourceLocation syntaxId = testId("gametest_syntax_broken");
        DiagnosticIssue syntax = findIssue(report, "guns", syntaxId, DiagnosticIssue.CODE_PARSE_ERROR);
        helper.assertTrue(syntax.severity() == DiagnosticIssue.Severity.ERROR,
                "syntax error should be ERROR: " + syntax);
        helper.assertTrue(syntax.message().contains("Failed to parse " + SYNTAX_GUN_FILE),
                "syntax diagnostic should include the file location: " + syntax);
        helper.assertTrue(syntax.message().toLowerCase().contains("line 1"),
                "syntax diagnostic should preserve the original parser text: " + syntax);

        DiagnosticIssue missing = findIssue(report, "plugins", testId("gametest_missing_icon"),
                DiagnosticIssue.CODE_PARSE_ERROR);
        helper.assertTrue(missing.severity() == DiagnosticIssue.Severity.ERROR,
                "missing field should be ERROR: " + missing);
        helper.assertTrue("/item_icon".equals(missing.jsonPointer()),
                "missing item_icon should keep its field pointer: " + missing);
        helper.assertTrue(missing.message().contains("data/mtest/modularshoot/plugins/gametest_missing_icon.json"),
                "missing-field diagnostic should include the file location: " + missing);
        helper.assertTrue(missing.message().contains("item_icon"),
                "missing-field diagnostic should preserve the original codec text: " + missing);

        DiagnosticIssue probe = findIssue(report, "guns", testId("gametest_probe_unknown"),
                DiagnosticIssue.CODE_UNKNOWN_FIELD);
        helper.assertTrue(probe.severity() == DiagnosticIssue.Severity.WARN,
                "unknown_field is a WARN outside strict mode: " + probe);
        helper.assertTrue("/probe_unknown_field".equals(probe.jsonPointer()),
                "unknown-field diagnostic should keep its field pointer: " + probe);

        if (afterReload) {
            DiagnosticIssue reloadBad = findIssue(report, "guns",
                    testId("gametest_reload_syntax_broken"), DiagnosticIssue.CODE_PARSE_ERROR);
            helper.assertTrue(reloadBad.severity() == DiagnosticIssue.Severity.ERROR,
                    "new broken gun should be ERROR after /reload: " + reloadBad);
            helper.assertTrue(reloadBad.message().contains("Failed to parse " + RELOAD_BAD_GUN_FILE),
                    "new broken gun should include its own file location: " + reloadBad);
            helper.assertTrue(reloadBad.message().toLowerCase().contains("line 1"),
                    "new broken gun should preserve the original parser text: " + reloadBad);
        }
    }

    private static void assertGlobalReloadReport(GameTestHelper helper, ValidationReport baseline,
                                                 int expectedFailures) {
        // ValidationReport.recordAll copies issues only; reload counts are
        // measured on each fresh ValidationReport and logged by the listener.
        ValidationReport global = ValidationReport.global();
        helper.assertTrue(global.statsFor("guns").isEmpty(),
                "global report is an issue registry and must not expose stale load counts");
        DiagnosticIssue syntax = findIssue(global, "guns", testId("gametest_syntax_broken"),
                DiagnosticIssue.CODE_PARSE_ERROR);
        helper.assertTrue(syntax.severity() == DiagnosticIssue.Severity.ERROR,
                "global report should retain the reload ERROR: " + syntax);
        helper.assertTrue(syntax.message().contains("Failed to parse " + SYNTAX_GUN_FILE),
                "global report should include the original error location: " + syntax);
        helper.assertTrue(syntax.message().toLowerCase(java.util.Locale.ROOT).contains("line 1"),
                "global report should include the original parser text: " + syntax);
        findIssue(global, "guns", testId("gametest_probe_unknown"),
                DiagnosticIssue.CODE_UNKNOWN_FIELD);
        DiagnosticIssue missing = findIssue(global, "plugins", testId("gametest_missing_icon"),
                DiagnosticIssue.CODE_PARSE_ERROR);
        helper.assertTrue(missing.message().contains("item_icon"),
                "global report should include the rejected plugin codec text: " + missing);
        if (expectedFailures == 2) {
            DiagnosticIssue reloadBad = findIssue(global, "guns",
                    testId("gametest_reload_syntax_broken"), DiagnosticIssue.CODE_PARSE_ERROR);
            helper.assertTrue(reloadBad.message().contains("Failed to parse " + RELOAD_BAD_GUN_FILE),
                    "global report should include the new error after /reload: " + reloadBad);
            helper.assertTrue(reloadBad.message().toLowerCase(java.util.Locale.ROOT).contains("line 1"),
                    "global report should include the new parser text after /reload: " + reloadBad);
        }
    }

    private static void assertTenSummaries(GameTestHelper helper, String output,
                                           ValidationReport report) {
        long summaryLines = output.lines().map(String::trim)
                .filter(line -> line.startsWith("Loaded ")).count();
        helper.assertTrue(summaryLines == 10,
                "expected ten summary lines, got " + summaryLines + " in:\n" + output);
        List<DatapackLoadSummary> summaries = DatapackLoadSummary.fromReport(report);
        helper.assertTrue(summaries.size() == 10, "expected ten report summaries: " + summaries);
        for (DatapackLoadSummary summary : summaries) {
            helper.assertTrue(output.contains(summary.formatSummary()),
                    "validate output is missing summary '" + summary.formatSummary() + "':\n" + output);
        }
    }

    private static DiagnosticIssue findIssue(ValidationReport report, String source,
                                             ResourceLocation id, String code) {
        return report.issues().stream()
                .filter(issue -> source.equals(issue.source()) && id.equals(issue.id())
                        && code.equals(issue.code()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing " + code + " for " + source + " " + id
                        + " in " + report.issues()));
    }

    private static ResourceLocation testId(String path) {
        return ResourceLocation.fromNamespaceAndPath(TEST_NAMESPACE, path);
    }

    private static void assertLoaderRejected(GameTestHelper helper,
                                              List<DatapackLoadErrors.LoadError> errors,
                                              String registryPath, ResourceLocation id,
                                              String expectedFile, String expectedMessagePart) {
        DatapackLoadErrors.LoadError error = errors.stream()
                .filter(candidate -> registryPath.equals(candidate.registry().getPath())
                        && id.equals(candidate.id()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("real registry loader did not reject "
                        + registryPath + " " + id + ": " + errors));
        helper.assertTrue(error.filePath().equals(expectedFile),
                "rejected entry should report its source file: " + error);
        helper.assertTrue(error.message().toLowerCase(java.util.Locale.ROOT)
                        .contains(expectedMessagePart.toLowerCase(java.util.Locale.ROOT)),
                "rejected entry should preserve the original parser/codec text: " + error);
    }

    private static int runValidateCommand(MinecraftServer server, ServerLevel level,
                                          RecordingCommandSource sink) {
        return executeCommand(server, level, sink, "modularshoot validate");
    }

    private static int executeCommand(MinecraftServer server, ServerLevel level,
                                      RecordingCommandSource sink, String command) {
        CommandSourceStack stack = new CommandSourceStack(sink, Vec3.ZERO, Vec2.ZERO, level, 2,
                "gametest", Component.literal("gametest"), server, null);
        try {
            return server.getCommands().getDispatcher().execute(command, stack);
        } catch (CommandSyntaxException e) {
            throw new AssertionError("command failed to parse: " + command, e);
        }
    }

    /** Captures both sendSuccess and sendFailure text; accepts both feedback kinds. */
    private static final class RecordingCommandSource implements CommandSource {
        final List<String> messages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component component) {
            messages.add(component.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    /**
     * The common config exposes strict_data only as a config value. Tests flip
     * the live value through its private field and always restore the original
     * value in finally; no config file is written.
     */
    private static void setStrictData(boolean enabled) {
        try {
            Field field = ModularShootCommonConfig.class.getDeclaredField("STRICT_DATA");
            field.setAccessible(true);
            Object value = field.get(null);
            if (!(value instanceof ModConfigSpec.BooleanValue booleanValue)) {
                throw new IllegalStateException("STRICT_DATA is not a boolean config value: " + value);
            }
            booleanValue.set(enabled);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unable to toggle strict_data for GameTest", e);
        }
    }

    private static Map<String, String> frameworkRegistryFingerprint(MinecraftServer server) {
        RegistryAccess access = liveRegistryAccess(server);
        Map<String, String> snapshot = new LinkedHashMap<>();
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.GUNS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.PLUGINS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.PLUGIN_TYPES_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.TRAITS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.STATES_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.ATTRIBUTE_META_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.VARIANTS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.GUN_ITEMS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.PLUGIN_ITEMS_KEY);
        appendRegistryFingerprint(snapshot, access, ModularShootRegistries.SHOOTERS_KEY);
        return snapshot;
    }

    private static <T> void appendRegistryFingerprint(Map<String, String> snapshot,
                                                       RegistryAccess access,
                                                       ResourceKey<? extends Registry<T>> key) {
        Registry<T> registry = access.registryOrThrow(key);
        StringBuilder value = new StringBuilder()
                .append(System.identityHashCode(registry)).append(':').append(registry.size());
        registry.entrySet().forEach(entry -> value.append('|')
                .append(entry.getKey().location()).append('=')
                .append(System.identityHashCode(entry.getValue())));
        snapshot.put(key.location().toString(), value.toString());
    }

    /**
     * Returns the live datapack registry view owned by the reloadable resource
     * manager. {@code MinecraftServer.registryAccess()} only exposes the
     * startup layers and keeps returning the pre-reload entries after /reload.
     */
    private static RegistryAccess liveRegistryAccess(MinecraftServer server) {
        return server.reloadableRegistries().get();
    }

    private record LoadedRegistryView(RegistryAccess.Frozen access,
                                      List<DatapackLoadErrors.LoadError> errors) {
    }

    /**
     * Loads the modded datapack registries through the real public loader.
     * The mixin filters only framework entry errors; draining them here keeps
     * this direct invocation from leaking into a later reload listener run.
     */
    private static LoadedRegistryView loadRegistryThroughRealLoader(MinecraftServer server) {
        RegistryAccess.Frozen access = RegistryDataLoader.load(
                server.getResourceManager(),
                server.registryAccess(),
                DataPackRegistriesHooks.getDataPackRegistries());
        return new LoadedRegistryView(access, DatapackLoadErrors.drain());
    }

    private static void writeDiagnosticPack(Path root, boolean reloadVariant) throws IOException {
        int packFormat = net.minecraft.SharedConstants.getCurrentVersion()
                .getPackVersion(PackType.SERVER_DATA);
        writeDiagnosticFile(root, "pack.mcmeta", "{\"pack\":{\"pack_format\":" + packFormat
                + ",\"description\":\"ModularShoot GameTest diagnostics\"}}");
        writeDiagnosticFile(root, GOOD_GUN_FILE,
                "{\"name\":\"GameTest Diagnostic Good Gun\",\"texture\":\"" + GUN_TEXTURE + "\"}");
        writeDiagnosticFile(root, SYNTAX_GUN_FILE, "{\"texture\": ");
        writeDiagnosticFile(root, PROBE_GUN_FILE,
                "{\"name\":\"GameTest Strict Probe\",\"texture\":\"" + GUN_TEXTURE
                        + "\",\"probe_unknown_field\":true}");
        writeDiagnosticFile(root, MISSING_PLUGIN_FILE, "{\"priority\":5}");
        if (reloadVariant) {
            writeDiagnosticFile(root, RELOAD_GOOD_GUN_FILE,
                    "{\"name\":\"Reloaded Good Gun\",\"texture\":\"" + GUN_TEXTURE + "\"}");
            writeDiagnosticFile(root, RELOAD_BAD_GUN_FILE, "{\"texture\": ");
        }
    }

    private static void writeDiagnosticFile(Path root, String relative, String content)
            throws IOException {
        Path target = root.resolve(relative);
        Files.createDirectories(target.getParent());
        Files.writeString(target, content, StandardCharsets.UTF_8);
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    /** Temporary pack source that can be deactivated for cleanup without touching other sources. */
    private static final class DiagnosticPackSource implements RepositorySource {
        private final Path root;
        private final Pack pack;
        private volatile boolean active = true;

        DiagnosticPackSource(Path root) {
            this.root = root;
            PackLocationInfo location = new PackLocationInfo(TEST_PACK_ID,
                    Component.literal("ModularShoot GameTest diagnostics"), PackSource.DEFAULT,
                    Optional.empty());
            Pack.ResourcesSupplier resources = new PathPackResources.PathResourcesSupplier(root);
            Pack created = Pack.readMetaAndCreate(location, resources, PackType.SERVER_DATA,
                    new PackSelectionConfig(false, Pack.Position.TOP, false));
            if (created == null) {
                throw new IllegalStateException("Synthetic diagnostic pack metadata is unreadable: " + root);
            }
            this.pack = created;
        }

        @Override
        public void loadPacks(Consumer<Pack> onLoad) {
            if (active) {
                onLoad.accept(pack);
            }
        }

        void close() throws IOException {
            active = false;
            deleteRecursively(root);
        }
    }
}
