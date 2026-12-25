package org.yanbwe.modularshoot.datapack;

import com.google.gson.JsonParser;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Unknown-field diagnostics: default WARN, strict ERROR, precise field paths. */
class SchemaValidatorTest {

    private static final ResourceLocation ID = ResourceLocation.parse("mypack:test");

    @Test
    void unknownTopLevelFieldIsWarningWithPointer() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("guns", ID,
                JsonParser.parseString("{\"texture\":\"m:tex\",\"bogus\":1}"), false);
        assertEquals(1, issues.size());
        DiagnosticIssue issue = issues.get(0);
        assertEquals(DiagnosticIssue.Severity.WARN, issue.severity());
        assertEquals("guns", issue.source());
        assertEquals(ID, issue.id());
        assertEquals("/bogus", issue.jsonPointer());
        assertEquals(DiagnosticIssue.CODE_UNKNOWN_FIELD, issue.code());
    }

    @Test
    void strictModePromotesUnknownFieldToError() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("guns", ID,
                JsonParser.parseString("{\"texture\":\"m:tex\",\"bogus\":1}"), true);
        assertEquals(1, issues.size());
        assertEquals(DiagnosticIssue.Severity.ERROR, issues.get(0).severity());
        assertEquals(DiagnosticIssue.CODE_UNKNOWN_FIELD, issues.get(0).code());
    }

    @Test
    void declaredFieldsProduceNoIssues() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("guns", ID, JsonParser.parseString("""
                {"texture":"m:tex","stats":{"fire_rate":5.0},"extra_values":{"any_pack:custom":1.0}}
                """), true);
        assertTrue(issues.isEmpty());
    }

    @Test
    void nestedBulletStyleUnknownFieldUsesNestedPointer() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("guns", ID, JsonParser.parseString("""
                {"texture":"m:tex","bullet_style":{"base":{"render_mode":"default","typo":1},"modifiers":[]}}
                """), false);
        assertEquals(1, issues.size());
        assertEquals("/bullet_style/base/typo", issues.get(0).jsonPointer());
    }

    @Test
    void pluginModifierEntryUnknownFieldUsesIndexedPointer() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("plugins", ID, JsonParser.parseString("""
                {"item_icon":"m:icon","modifiers":[{"attribute":"fire_rate","operation":"add","value":1.0,"oops":true}]}
                """), false);
        assertEquals(1, issues.size());
        assertEquals("/modifiers/0/oops", issues.get(0).jsonPointer());
        assertEquals(DiagnosticIssue.Severity.WARN, issues.get(0).severity());
    }

    @Test
    void unknownNestedModifierTypeIsNotMisreported() {
        List<DiagnosticIssue> issues = SchemaValidator.validate("guns", ID, JsonParser.parseString("""
                {"texture":"m:tex","bullet_style":{"modifiers":[{"type":"custom_future_modifier","anything":1}]}}
                """), true);
        assertTrue(issues.isEmpty());
    }

    @Test
    void headlessStrictFlagFallsBackToDefaultFalse() {
        assertFalse(SchemaValidator.isStrictDataEnabled());
    }
}
