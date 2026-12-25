package org.yanbwe.modularshoot.datapack;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Capture routing: diagnostics go to the active report and never to the global report. */
class DatapackErrorHandlerCaptureTest {

    @Test
    void capturedWarningsCarrySourcePointerAndSkipGlobalReport() {
        ResourceLocation id = ResourceLocation.parse("mypack:capture_probe");
        String marker = "captured probe warning";
        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture capture = DatapackErrorHandler.capture(report, "guns")) {
            DatapackErrorHandler.logReferenceWarning(id, "/stats/fire_rate", marker);
            DatapackErrorHandler.logReferenceWarning(id, marker);
        }
        assertEquals(2, report.issues().size());
        DiagnosticIssue first = report.issues().get(0);
        assertEquals(DiagnosticIssue.Severity.WARN, first.severity());
        assertEquals("guns", first.source());
        assertEquals(id, first.id());
        assertEquals("/stats/fire_rate", first.jsonPointer());
        assertEquals(marker, first.message());
        assertEquals("", report.issues().get(1).jsonPointer());
        assertTrue(ValidationReport.global().issues().stream()
                .noneMatch(issue -> marker.equals(issue.message())),
                "captured diagnostics must not leak into the global report");
    }

    @Test
    void reportRoutesBySeverityIntoCapture() {
        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture capture = DatapackErrorHandler.capture(report, "plugins")) {
            DatapackErrorHandler.report(new DiagnosticIssue(DiagnosticIssue.Severity.ERROR,
                    "plugins", ResourceLocation.parse("mypack:p"), "/modifiers/0/attribute",
                    DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE, "bad attribute"));
        }
        assertEquals(1, report.issues().size());
        assertEquals(DiagnosticIssue.Severity.ERROR, report.issues().get(0).severity());
    }
}
