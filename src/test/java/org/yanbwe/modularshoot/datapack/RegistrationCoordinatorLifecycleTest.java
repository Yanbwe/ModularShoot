package org.yanbwe.modularshoot.datapack;

import com.mojang.serialization.Lifecycle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lifecycle contract between Java API registration handles, the claims held by
 * {@link RegistrationCoordinator} and the source-conflict diagnostics produced
 * by a datapack reload (plan WP-01).
 *
 * <p>A reload with a datapack entry sharing a live Java API id produces exactly
 * one {@code WARN} and exactly one {@link ValidationReport} issue, both emitted
 * by {@code DefinitionResolver}. Once the final handle is unregistered, a
 * reload of the same datapack entry is conflict-free and silent about the id;
 * no stale legacy coordinator warning may survive.</p>
 */
class RegistrationCoordinatorLifecycleTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
    }

    private static ResourceLocation uniqueId(String discriminator) {
        return ResourceLocation.parse("wptest:lifecycle_" + discriminator + "_" + UUID.randomUUID());
    }

    private static GunDefinition gun(String path) {
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", path),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.of(), Map.of(), Map.of(), Map.of(),
                Optional.empty(), Map.of(), Map.of(), Optional.empty());
    }

    private static PluginDefinition plugin() {
        return new PluginDefinition(
                List.of(),
                0,
                ResourceLocation.parse("modularshoot:textures/plugin/icon.png"),
                TextureScaleMode.AUTO,
                List.of(),
                Map.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }

    private static RegistryAccess gunDatapack(ResourceLocation id, GunDefinition definition) {
        MappedRegistry<GunDefinition> registry = new MappedRegistry<>(
                ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
        Registry.register(registry, id, definition);
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    private static RegistryAccess pluginDatapack(ResourceLocation id, PluginDefinition definition) {
        MappedRegistry<PluginDefinition> registry = new MappedRegistry<>(
                ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
        Registry.register(registry, id, definition);
        return new RegistryAccess.ImmutableRegistryAccess(List.of(registry));
    }

    private static List<DiagnosticIssue> conflictsFor(ResourceLocation id) {
        return ValidationReport.global().conflicts().stream()
                .filter(issue -> issue.id().equals(id))
                .toList();
    }

    @Test
    void unregisteredJavaApiGunLeavesNoStaleReloadWarningOrReportIssue() {
        ResourceLocation id = uniqueId("released_gun");
        GunDefinition javaDef = gun("lifecycle_java_released");
        GunDefinition datapackDef = gun("lifecycle_datapack_after_release");
        RegistrationHandle handle = GunRegistry.registerGun(id, javaDef);
        assertTrue(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.GUNS_KEY, id),
                "registering a Java API gun must claim its id");
        assertTrue(RegistrationCoordinator.getJavaApiRegisteredIds(ModularShootRegistries.GUNS_KEY).contains(id));
        assertTrue(handle.unregister(), "the final handle withdraws the Java API registration");
        assertFalse(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.GUNS_KEY, id),
                "unregistering the final handle must release the coordinator claim");
        assertFalse(RegistrationCoordinator.getJavaApiRegisteredIds(ModularShootRegistries.GUNS_KEY).contains(id));

        RegistryAccess access = gunDatapack(id, datapackDef);
        try (LogCapture logs = new LogCapture()) {
            DatapackReloadListener.handleReloadComplete(access);

            List<String> mentions = logs.warningsContaining(id.toString());
            assertTrue(mentions.isEmpty(),
                    "a reload after unregistration must not warn about the released id: " + mentions);
            assertTrue(RegistrationCoordinator.findConflicts(ModularShootRegistries.GUNS_KEY, java.util.Set.of(id)).isEmpty(),
                    "the coordinator must report no conflict for the released id");
            assertTrue(RegistrationCoordinator.attemptDatapackOverride(ModularShootRegistries.GUNS_KEY, id),
                    "the datapack override is allowed once the Java API claim is released");
        }
        assertTrue(conflictsFor(id).isEmpty(), "ValidationReport must hold no conflict for the released id");
        ResolvedDefinition<GunDefinition> resolved = GunRegistry.getGunDefinition(access, id).orElseThrow();
        assertEquals(DefinitionSource.DATAPACK, resolved.source(), "the datapack entry now wins for the released id");
        assertSame(datapackDef, resolved.value());
        assertTrue(GunRegistry.getGun(access, id, DefinitionSource.JAVA_API).isEmpty());
    }

    @Test
    void liveJavaApiGunYieldsExactlyOneReloadWarningAndOneReportIssue() {
        ResourceLocation id = uniqueId("live_gun");
        GunDefinition javaDef = gun("lifecycle_java_live");
        GunDefinition datapackDef = gun("lifecycle_datapack_conflict");
        RegistrationHandle handle = GunRegistry.registerGun(id, javaDef);
        try {
            RegistryAccess access = gunDatapack(id, datapackDef);
            try (LogCapture logs = new LogCapture()) {
                DatapackReloadListener.handleReloadComplete(access);

                List<String> warnings = logs.warningsContaining(id.toString());
                assertEquals(1, warnings.size(),
                        "a live Java API conflict must emit exactly one WARN (resolver only): " + warnings);
                String warning = warnings.get(0);
                assertTrue(warning.startsWith("WARN|"), "the diagnostic must be logged at WARN: " + warning);
                assertTrue(warning.contains("Definition source conflict for guns '" + id + "'"),
                        "the single warning must be the resolver conflict diagnostic: " + warning);
                assertTrue(warning.contains("JAVA_API overrides DATAPACK"), warning);
                assertFalse(warning.contains("was ignored"),
                        "the legacy coordinator 'was ignored' warning must not be emitted for definition registries");
            }

            List<DiagnosticIssue> issues = conflictsFor(id);
            assertEquals(1, issues.size(), "ValidationReport must record exactly one conflict issue: " + issues);
            DiagnosticIssue issue = issues.get(0);
            assertEquals(DiagnosticIssue.Severity.WARN, issue.severity());
            assertEquals(DiagnosticIssue.CODE_SOURCE_CONFLICT, issue.code());
            assertTrue(issue.message().contains("JAVA_API overrides DATAPACK"), issue.message());

            try (LogCapture logs = new LogCapture()) {
                assertSame(javaDef, GunRegistry.getGun(access, id).orElseThrow(),
                        "the Java API definition stays the winner");
                assertSame(datapackDef, GunRegistry.getGun(access, id, DefinitionSource.DATAPACK).orElseThrow());
                assertTrue(logs.warningsContaining(id.toString()).isEmpty(),
                        "resolving the already-reported conflict must not log it again");
            }
            assertEquals(1, conflictsFor(id).size(), "resolving the conflict must not duplicate the report issue");
        } finally {
            assertTrue(handle.unregister());
        }
        assertFalse(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.GUNS_KEY, id));
        assertTrue(conflictsFor(id).isEmpty(), "withdrawing the Java API registration clears its conflict diagnostics");
    }

    @Test
    void liveJavaApiPluginConflictIsReportedOnceByResolverOnly() {
        ResourceLocation id = uniqueId("live_plugin");
        PluginDefinition javaDef = plugin();
        RegistrationHandle handle = PluginRegistry.registerPlugin(id, javaDef);
        try {
            assertTrue(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.PLUGINS_KEY, id),
                    "registering a Java API plugin must claim its id");
            RegistryAccess access = pluginDatapack(id, plugin());
            try (LogCapture logs = new LogCapture()) {
                DatapackReloadListener.handleReloadComplete(access);
                List<String> warnings = logs.definitionConflictWarningsContaining(id.toString());
                assertEquals(1, warnings.size(),
                        "a live Java API plugin conflict must emit exactly one WARN: " + warnings);
                assertTrue(warnings.get(0).contains("Definition source conflict for plugins '" + id + "'"),
                        warnings.get(0));
                assertTrue(warnings.get(0).contains("JAVA_API overrides DATAPACK"), warnings.get(0));
                assertFalse(warnings.get(0).contains("was ignored"), warnings.get(0));
            }
            List<DiagnosticIssue> issues = conflictsFor(id);
            assertEquals(1, issues.size(), "ValidationReport must record exactly one plugin conflict: " + issues);
            assertSame(javaDef, PluginRegistry.getPlugin(access, id).orElseThrow());
        } finally {
            assertTrue(handle.unregister());
        }
        assertFalse(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.PLUGINS_KEY, id));
        assertTrue(conflictsFor(id).isEmpty());
    }

    @Test
    void supersededHandleDoesNotReleaseReplacementClaim() {
        ResourceLocation id = uniqueId("superseded_gun");
        RegistrationHandle first = GunRegistry.registerGun(id, gun("lifecycle_first"));
        RegistrationHandle second = null;
        try {
            second = GunRegistry.registerGun(id, gun("lifecycle_second"));
            assertFalse(first.isActive(), "the superseded handle becomes inert");
            assertFalse(first.unregister(), "unregistering a superseded handle is a no-op");
            assertTrue(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.GUNS_KEY, id),
                    "the superseded handle must not release the replacement's claim");

            assertTrue(second.unregister(), "the replacement handle is the final one");
            second = null;
            assertFalse(RegistrationCoordinator.isJavaApiRegistered(ModularShootRegistries.GUNS_KEY, id),
                    "the final handle releases the claim");
            RegistryAccess access = gunDatapack(id, gun("lifecycle_datapack_superseded"));
            try (LogCapture logs = new LogCapture()) {
                DatapackReloadListener.handleReloadComplete(access);
                assertTrue(logs.warningsContaining(id.toString()).isEmpty(),
                        "no stale warning may mention the id after the final handle unregisters");
            }
            assertTrue(conflictsFor(id).isEmpty());
            assertEquals(DefinitionSource.DATAPACK, GunRegistry.getGunDefinition(access, id).orElseThrow().source());
        } finally {
            first.unregister();
            if (second != null) {
                second.unregister();
            }
        }
    }

    /** Collects formatted log messages from the root Log4j logger for one test. */
    private static final class LogCapture extends AbstractAppender implements AutoCloseable {
        private final org.apache.logging.log4j.core.Logger root;
        private final List<String> messages = Collections.synchronizedList(new ArrayList<>());

        LogCapture() {
            super("registration-lifecycle-test-" + UUID.randomUUID(), null, null, false, new Property[0]);
            this.root = (org.apache.logging.log4j.core.Logger) LogManager.getRootLogger();
            start();
            root.addAppender(this);
        }

        @Override
        public void append(LogEvent event) {
            messages.add(event.getLevel().name() + "|" + event.getLoggerName() + "|"
                    + event.getMessage().getFormattedMessage());
        }

        List<String> warningsContaining(String needle) {
            synchronized (messages) {
                return messages.stream()
                        .filter(message -> message.startsWith("WARN|") && message.contains(needle))
                        .toList();
            }
        }

        /**
         * Narrows id mentions to registration-conflict diagnostics: the resolver
         * conflict WARN and the legacy coordinator "was ignored" WARN. Other
         * validation warnings (for example an empty plugin tag list) also
         * mention the id but are unrelated to registration conflicts.
         */
        List<String> definitionConflictWarningsContaining(String needle) {
            return warningsContaining(needle).stream()
                    .filter(message -> message.contains("Definition source conflict")
                            || message.contains("was ignored")
                            || message.contains("Datapack registration of"))
                    .toList();
        }

        @Override
        public void close() {
            root.removeAppender(this);
            stop();
        }
    }
}
