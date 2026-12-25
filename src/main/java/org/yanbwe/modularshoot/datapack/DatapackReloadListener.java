package org.yanbwe.modularshoot.datapack;

import java.util.List;
import java.util.Set;

import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;

/**
 * NeoForge reload listener for framework-specific post-reload logic.
 *
 * <p>The ten dynamic registries are decoded by the vanilla registry loader
 * (narrowly wrapped by {@code RegistryDataLoaderMixin} so a broken framework
 * entry is skipped instead of aborting the whole reload). This listener then
 * runs the diagnostic pass: {@link DatapackValidator} re-reads the raw files
 * for field-level problems and runs the cross-table checks against the
 * freshly loaded entries, all captured into one {@link ValidationReport}.
 * The report is logged, copied into {@link ValidationReport#global()}, and
 * rendered through {@link DatapackLoadSummary}.</p>
 *
 * <p>Afterwards the listener records binding registration conflicts,
 * refreshes resolver source-conflict diagnostics, completes the DATAPACK
 * load phase, advances {@link DefinitionGeneration}, and lets
 * {@link ReloadBehaviorHandler} refresh creative tabs and online players.</p>
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class DatapackReloadListener extends SimplePreparableReloadListener<Void> {

    /** Singleton instance — the event handler is static but the listener must be an instance. */
    private static final DatapackReloadListener INSTANCE = new DatapackReloadListener();

    /** Diagnostic codes regenerated on every reload; stale copies are dropped first. */
    private static final Set<String> RELOAD_DIAGNOSTIC_CODES = Set.of(
            DiagnosticIssue.CODE_REFERENCE_WARNING,
            DiagnosticIssue.CODE_PARSE_ERROR,
            DiagnosticIssue.CODE_LOAD_ERROR,
            DiagnosticIssue.CODE_UNKNOWN_FIELD,
            DiagnosticIssue.CODE_INVALID_MODIFIER_ATTRIBUTE,
            DiagnosticIssue.CODE_INVALID_FIRE_RATE,
            DiagnosticIssue.CODE_DUPLICATE_MODIFIER);

    /**
     * Captured from {@link AddReloadListenerEvent} so {@code apply} can access
     * the reloaded registries. {@code volatile} for cross-thread visibility:
     * the event fires on the thread that drives the reload, while
     * {@code apply} runs on the game thread.
     */
    private volatile RegistryAccess registryAccess;

    private DatapackReloadListener() {
    }

    /**
     * Registers this listener on each reload and captures the registry
     * access for use in the {@code apply} phase.
     *
     * @param event the add-reload-listener event (game bus)
     */
    @SubscribeEvent
    public static void onAddReloadListener(AddReloadListenerEvent event) {
        INSTANCE.registryAccess = event.getRegistryAccess();
        event.addListener(INSTANCE);
    }

    /** No preparation work — registries are already loaded before the event fires. */
    @Override
    protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        return null;
    }

    /**
     * Reload-phase entry point (game thread). Delegates with the reload's
     * resource manager when registry access was captured.
     */
    @Override
    protected void apply(Void prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
        if (registryAccess != null) {
            handleReloadComplete(registryAccess, resourceManager);
        }
    }

    /**
     * Headless reload entry point without raw resource access. Builds the
     * report from loaded registry entries, pending loader errors and the
     * cross-table checks.
     *
     * @param access the reloaded registry access
     */
    static void handleReloadComplete(RegistryAccess access) {
        handleReloadComplete(access, null);
    }

    /**
     * Executes the post-reload diagnostic and refresh logic.
     *
     * @param access    the reloaded registry access (all registries frozen)
     * @param resources the reload's resource manager, or {@code null} when
     *                  only registry-derived validation is possible
     */
    static void handleReloadComplete(RegistryAccess access, ResourceManager resources) {
        // Collect each registry's entries/keyset exactly once and share that
        // single view across diagnostics and conflict checks.
        ReloadSharedEntries shared = new ReloadSharedEntries(access);
        ModularShoot.LOGGER.info(
                "ModularShoot datapack reload complete — running post-reload validation.");
        // Diagnostics describe the previous datapack view; regenerate them.
        ValidationReport.global().removeIf(
                issue -> RELOAD_DIAGNOSTIC_CODES.contains(issue.code()));
        LoadOrderManager.enterPhase(LoadOrderManager.LoadPhase.DATAPACK);
        List<DatapackLoadErrors.LoadError> loadErrors = DatapackLoadErrors.drain();
        ValidationReport report = resources != null
                ? DatapackValidator.validate(resources, access,
                        SchemaValidator.isStrictDataEnabled(), loadErrors)
                : DatapackValidator.validateWithoutResources(shared, access, false, loadErrors);
        for (DiagnosticIssue issue : report.issues()) {
            switch (issue.severity()) {
                case ERROR -> ModularShoot.LOGGER.error("{}", issue.format());
                case WARN -> ModularShoot.LOGGER.warn("{}", issue.format());
                case INFO -> ModularShoot.LOGGER.info("{}", issue.format());
            }
        }
        ValidationReport.global().recordAll(report);
        List<DatapackLoadSummary> summaries = DatapackLoadSummary.fromReport(report);
        ModularShoot.LOGGER.info(DatapackLoadSummary.formatAllSummaries(summaries));
        checkBindingRegistrationConflicts(shared);
        refreshResolverConflicts(shared, access);
        LoadOrderManager.completePhase(LoadOrderManager.LoadPhase.DATAPACK);
        // The datapack apply is complete: derived caches keyed on the
        // generation must not serve results computed from the previous view.
        DefinitionGeneration.increment();
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (server != null) {
            ReloadBehaviorHandler.onReloadComplete(access, server);
        } else if (resources == null) {
            ModularShoot.LOGGER.warn(
                    "MinecraftServer unavailable after datapack reload — skipping creative-tab and player-inventory refresh.");
        } else {
            // Normal client initial reload has no running server; this is not
            // an anomaly worth a warning.
            ModularShoot.LOGGER.debug(
                    "MinecraftServer unavailable after datapack reload — skipping creative-tab and player-inventory refresh.");
        }
    }

    /**
     * Recomputes the resolver's source-conflict diagnostics against the
     * datapack ids of the freshly applied reload. Reuses the memoised id sets
     * of {@code shared}, so no registry is traversed again.
     */
    private static void refreshResolverConflicts(ReloadSharedEntries shared, RegistryAccess access) {
        refreshResolverConflicts(shared, access, DefinitionResolver.GUNS, ModularShootRegistries.GUNS_KEY);
        refreshResolverConflicts(shared, access, DefinitionResolver.PLUGINS, ModularShootRegistries.PLUGINS_KEY);
        refreshResolverConflicts(shared, access, DefinitionResolver.SHOOTERS, ModularShootRegistries.SHOOTERS_KEY);
        refreshResolverConflicts(shared, access, DefinitionResolver.VARIANTS, ModularShootRegistries.VARIANTS_KEY);
        refreshResolverConflicts(shared, access, DefinitionResolver.STATES, ModularShootRegistries.STATES_KEY);
        refreshResolverConflicts(shared, access, DefinitionResolver.PLUGIN_TYPES,
                ModularShootRegistries.PLUGIN_TYPES_KEY);
    }

    private static <T> void refreshResolverConflicts(ReloadSharedEntries shared, RegistryAccess access,
            DefinitionResolver.Kind<T> kind, ResourceKey<Registry<T>> registryKey) {
        DefinitionResolver.refreshDatapackConflicts(kind, shared.keys(registryKey), access);
    }

    /**
     * Emits the legacy Java-API claim warning for the two item-binding
     * tables ({@code gun_items}, {@code plugin_items}). Definition registries
     * are handled by {@link #refreshResolverConflicts}.
     */
    private static void checkBindingRegistrationConflicts(ReloadSharedEntries shared) {
        checkConflictsForRegistry(shared, ModularShootRegistries.GUN_ITEMS_KEY);
        checkConflictsForRegistry(shared, ModularShootRegistries.PLUGIN_ITEMS_KEY);
    }

    private static <T> void checkConflictsForRegistry(
            ReloadSharedEntries shared, ResourceKey<Registry<T>> registryKey) {
        Set<ResourceLocation> datapackIds = shared.keys(registryKey);
        Set<ResourceLocation> conflicts =
                RegistrationCoordinator.findConflicts(registryKey, datapackIds);
        for (ResourceLocation conflictId : conflicts) {
            RegistrationCoordinator.attemptDatapackOverride(registryKey, conflictId);
        }
    }
}
