package org.yanbwe.modularshoot.datapack;

import com.google.gson.JsonParser;
import com.mojang.serialization.Lifecycle;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageType;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.state.StateDefinition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Cross-table diagnostics carry field paths and are captured without touching the global report. */
class CrossReferenceDiagnosticsTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static void assertWarning(ValidationReport report, String pointer, String source) {
        DiagnosticIssue issue = report.issues().stream()
                .filter(i -> pointer.equals(i.jsonPointer())).findFirst()
                .orElseThrow(() -> new AssertionError("missing warning at " + pointer + " in " + report.issues()));
        assertEquals(DiagnosticIssue.Severity.WARN, issue.severity());
        assertEquals(source, issue.source());
        assertEquals(DiagnosticIssue.CODE_REFERENCE_WARNING, issue.code());
    }

    @Test
    void shooterStatsTraitsAndSoundReportFieldPaths() {
        ResourceLocation hitDamage = ResourceLocation.parse("modularshoot:hit_damage");
        MappedRegistry<AttributeMeta> metaRegistry = new MappedRegistry<>(
                ModularShootRegistries.ATTRIBUTE_META_KEY, Lifecycle.stable());
        Registry.register(metaRegistry, hitDamage, AttributeMeta.of(hitDamage, 1.0));
        MappedRegistry<Trait> traitRegistry = new MappedRegistry<>(
                ModularShootRegistries.TRAITS_KEY, Lifecycle.stable());
        MappedRegistry<ShooterDefinition> shooterRegistry = new MappedRegistry<>(
                ModularShootRegistries.SHOOTERS_KEY, Lifecycle.stable());
        ResourceLocation shooterId = ResourceLocation.parse("mypack:shooter");
        ShooterDefinition shooter = new ShooterDefinition(
                Map.of(hitDamage, 6.0, ResourceLocation.parse("mypack:missing_stat"), 1.0),
                Map.of(ResourceLocation.parse("mypack:missing_trait"), true),
                Optional.empty(),
                Optional.of(new ShooterDefinition.ShootSound(
                        ResourceLocation.parse("mypack:missing_sound"), 1.0F, 1.0F)),
                List.of());
        Registry.register(shooterRegistry, shooterId, shooter);
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(
                List.of(metaRegistry, traitRegistry, shooterRegistry));

        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "shooters")) {
            CrossReferenceValidator.validateShooters(access, Map.of(shooterId, shooter));
        }
        assertWarning(report, "/stats/mypack:missing_stat", "shooters");
        assertWarning(report, "/traits/mypack:missing_trait", "shooters");
        assertWarning(report, "/shoot_sound/id", "shooters");
        assertTrue(report.issuesWithCode(DiagnosticIssue.CODE_REFERENCE_WARNING).size() >= 3);
        assertFalse(report.issues().stream().anyMatch(i -> hitDamage.toString().equals(i.jsonPointer())));
    }

    @Test
    void variantDamageTypeAndNonFiniteWeightReportFieldPaths() {
        MappedRegistry<DamageType> damageRegistry = new MappedRegistry<>(
                Registries.DAMAGE_TYPE, Lifecycle.stable());
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of(damageRegistry));
        ResourceLocation variantId = ResourceLocation.parse("mypack:variant");
        VariantDefinition variant = new VariantDefinition(Double.NaN, Map.of(), Map.of(),
                Optional.of(ResourceLocation.parse("mypack:missing_damage_type")), Optional.empty());
        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "variants")) {
            CrossReferenceValidator.validateVariants(access, Map.of(variantId, variant));
        }
        assertWarning(report, "/damage_type", "variants");
        assertWarning(report, "/base_weight", "variants");
    }

    @Test
    void extraValuesAreFreeFormAndDoNotWarn() {
        GunDefinition gun = GunDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"texture":"m:tex","extra_values":{"any_pack:custom_key":1.0}}
                """)).getOrThrow(msg -> new AssertionError(msg));
        ResourceLocation gunId = ResourceLocation.parse("mypack:gun");
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of());
        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "guns")) {
            GunDatapackLoader.validateGuns(Map.of(gunId, gun));
            CrossReferenceValidator.validateGuns(access, Map.of(gunId, gun));
        }
        assertTrue(report.issues().isEmpty(), "extra_values keys are extension names, not table references: "
                + report.issues());
    }

    private static StateDefinition stateWithReference(ResourceLocation referenced) {
        String json = """
                {"domain":"gun","value_type":"int","default_value":0,
                 "display":{"name":"lang:test.state","color":"#FFAA00",
                   "format":"lang:test.state.format","priority":10,"hide_default":true},
                 "visual_modifiers":[{"condition":{"state":"%s","domain":"gun",
                   "op":">=","value":3},
                   "modifiers":[{"type":"tint","color":[1.0,0.2,0.2,1.0]}]}]}
                """.formatted(referenced);
        return StateDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json))
                .getOrThrow(message -> new AssertionError("State fixture failed to decode: " + message));
    }

    @Test
    void stateConditionReportsMissingStateWithFieldPathAndKeepsValidReferenceQuiet() {
        ResourceLocation existingId = ResourceLocation.parse("mypack:visual_state");
        ResourceLocation brokenId = ResourceLocation.parse("mypack:broken_state");
        StateDefinition validReference = stateWithReference(existingId);
        StateDefinition missingReference = stateWithReference(ResourceLocation.parse("mypack:missing_state"));
        MappedRegistry<StateDefinition> stateRegistry = new MappedRegistry<>(
                ModularShootRegistries.STATES_KEY, Lifecycle.stable());
        Registry.register(stateRegistry, existingId, validReference);
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of(stateRegistry));

        ValidationReport report = new ValidationReport();
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(report, "states")) {
            CrossReferenceValidator.validateStates(access, Map.of(
                    existingId, validReference, brokenId, missingReference));
        }
        assertWarning(report, "/visual_modifiers/0/condition/state", "states");
        assertEquals(1, report.issues().size(), "the registered self-reference must not warn: " + report.issues());
        assertEquals(brokenId, report.issues().get(0).id());
        assertTrue(report.issues().get(0).message().contains("mypack:missing_state"));
    }

    @Test
    void pluginItemsBindingToJavaApiPluginIsNotReportedMissing() {
        ResourceLocation itemId = ResourceLocation.parse("minecraft:stick");
        ResourceLocation pluginId = ResourceLocation.parse("mypack:java_api_plugin");
        ResourceLocation bindingId = ResourceLocation.parse("mypack:api_binding");
        assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(itemId),
                "bootstrap must register the vanilla item used by this fixture");
        PluginItemBinding binding = new PluginItemBinding(itemId, pluginId);
        RegistryAccess access = new RegistryAccess.ImmutableRegistryAccess(List.of());

        ValidationReport before = new ValidationReport();
        try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(before, "plugin_items")) {
            ItemBindingValidator.validatePluginBindings(access, Map.of(bindingId, binding));
        }
        assertWarning(before, "/plugin", "plugin_items");
        assertTrue(before.issues().get(0).message().contains("Bound plugin not found: " + pluginId));

        PluginDefinition definition = PluginDefinition.CODEC.parse(JsonOps.INSTANCE,
                        JsonParser.parseString("{\"item_icon\":\"m:icon\"}"))
                .getOrThrow(message -> new AssertionError("Plugin fixture failed to decode: " + message));
        RegistrationHandle handle = PluginRegistry.registerPlugin(pluginId, definition);
        try {
            ValidationReport after = new ValidationReport();
            try (DatapackErrorHandler.Capture ignored = DatapackErrorHandler.capture(after, "plugin_items")) {
                ItemBindingValidator.validatePluginBindings(access, Map.of(bindingId, binding));
            }
            assertTrue(after.issues().isEmpty(),
                    "a Java API plugin satisfies the binding reference: " + after.issues());
        } finally {
            assertTrue(handle.unregister(), "fixture registration must be withdrawn");
        }
    }
}
