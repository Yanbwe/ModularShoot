package org.yanbwe.modularshoot.gametest;

import java.util.List;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.yanbwe.modularshoot.datapack.DatapackLoadSummary;
import org.yanbwe.modularshoot.datapack.DatapackValidator;
import org.yanbwe.modularshoot.datapack.ValidationReport;

/**
 * Server-side smoke tests for the unified datapack validation report used by
 * reload diagnostics and {@code /modularshoot validate}.
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class ReloadGameTests {

    @GameTest(template = "empty")
    public void validatorCoversAllTenRegistries(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        helper.assertTrue(server != null, "GameTest server should be available");
        ValidationReport report = DatapackValidator.validate(
                server.getResourceManager(), server.registryAccess());
        helper.assertTrue(report.sourceStats().size() == DatapackValidator.REGISTRIES.size(),
                "expected stats for all ten registries, got " + report.sourceStats().keySet());
        for (String registry : DatapackValidator.REGISTRIES) {
            var stats = report.statsFor(registry).orElse(null);
            helper.assertTrue(stats != null, "missing stats for " + registry);
            helper.assertTrue(stats.succeeded() + stats.failed() == stats.attempted(),
                    "counts must add up for " + registry + ": " + stats);
        }
        helper.assertTrue(report.statsFor("guns").orElseThrow().attempted() > 0,
                "shipped gun definitions should be discovered");
        List<DatapackLoadSummary> summaries = DatapackLoadSummary.fromReport(report);
        helper.assertTrue(summaries.size() == 10, "expected ten summaries, got " + summaries.size());
        helper.assertTrue(summaries.get(0).formatSummary().startsWith("Loaded "),
                "summary should be human readable: " + summaries.get(0).formatSummary());
        helper.succeed();
    }

    @GameTest(template = "empty")
    public void reloadDiagnosticsAreDeterministicForUnchangedData(GameTestHelper helper) {
        var server = helper.getLevel().getServer();
        ValidationReport first = DatapackValidator.validate(
                server.getResourceManager(), server.registryAccess());
        ValidationReport second = DatapackValidator.validate(
                server.getResourceManager(), server.registryAccess());
        helper.assertTrue(first.issues().equals(second.issues()),
                "validating unchanged datapacks twice must yield the same diagnostics");
        helper.assertTrue(first.sourceStats().equals(second.sourceStats()),
                "validating unchanged datapacks twice must yield the same counts");
        helper.succeed();
    }
}
