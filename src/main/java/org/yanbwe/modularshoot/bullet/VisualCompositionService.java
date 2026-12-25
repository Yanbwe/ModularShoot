package org.yanbwe.modularshoot.bullet;

import com.google.common.collect.ImmutableList;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.stream.Stream;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.gun.AttachLayerModifier;
import org.yanbwe.modularshoot.registry.gun.BulletStyle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.Modifier;
import org.yanbwe.modularshoot.registry.gun.ScaleModifier;
import org.yanbwe.modularshoot.registry.gun.TintModifier;
import org.yanbwe.modularshoot.state.StateDefinition;
import org.yanbwe.modularshoot.state.StateDomain;
import org.yanbwe.modularshoot.state.StateRegistry;
import org.yanbwe.modularshoot.state.StateWarnLogger;

/**
 * Pure-function composition service. Runs <em>exactly
 * once</em> per bullet at creation time; the produced
 * {@link ComposedBulletStyle} is cached on
 * {@link org.yanbwe.modularshoot.bullet.BulletRecord} and read back by every
 * {@code BulletSyncService.toFullBulletEntry} call site.
 *
 * <h2>Sources and priority</h2>
 *
 * <p>Five source groups stack additively into the composed style:</p>
 *
 * <ol>
 *   <li><b>Gun base/modifiers</b> (priority 0) &mdash; the
 *       {@link GunDefinition#bulletStyle()} of the firing gun.</li>
 *   <li><b>Installed plugin base/modifiers</b> (priority =
 *       {@link PluginDefinition#visualPriorityOrFallback()} &mdash; the
 *       plugin's {@code visual_priority} when declared, falling back to
 *       {@link PluginDefinition#priority()}) &mdash; each installed plugin's
 *       {@link PluginDefinition#bulletStyle()} in install order. Within a
 *       base-winner election, higher priority wins; equal priorities tie-break
 *       by install order (later-installed wins). All modifiers beyond base
 *       stack into the multiplicative scales/tints and the additive layers,</li>
 *   <li><b>Active trait modifiers</b> &mdash; every trait id in
 *       {@link BulletSnapshot#getTraits()} whose value is {@code true}
 *       contributes its {@link Trait#visualModifiers()}. Traits do not
 *       contribute a base.</li>
 *   <li><b>State condition modifiers</b> &mdash; each
 *       {@link StateDefinition.StateVisualModifier} whose
 *       condition holds against the per-bullet (first) or per-gun state map
 *       at creation time contributes its modifiers.</li>
 *   <li><b>Variant {@code bullet_style_override}</b> (priority
 *       {@code Integer.MAX_VALUE}) &mdash; the {@link BulletStyle} staged by
 *       the server-side variant roll via
 *       {@link BulletSnapshot#getVariantStyleOverride()}. Its base joins the
 *       base election at the highest possible priority and therefore always
 *       wins over gun/plugin/trait/state sources; its modifiers stack
 *       additively like any other source.</li>
 * </ol>
 *
 * <p>Base election: a variant-override candidate beats every non-override
 * candidate regardless of priority; among
 * non-overrides, last-wins by priority and later install at equal priority;
 * no candidate &rarr; {@link ComposedBulletStyle#FALLBACK_BASE}.</p>
 *
 * <h2>Compute</h2>
 *
 * <ul>
 *   <li>{@code renderScale} = &prod; of every top-level {@link ScaleModifier#value()}
 *       across all sources. NaN/&le;0 skipped + WARN; the running product is
 *       clamped finite &gt;0 at the end (default {@code 1.0}).</li>
 *   <li>{@code composedTint} = channel-wise &prod; of every top-level
 *       {@link TintModifier#color()}. Negative/NaN channels skip + WARN;
 *       values &gt;1 clamp to 1 (no warn).</li>
 *   <li>{@code layers} = every {@link AttachLayerModifier} across all sources,
 *       in source order. Per-layer scale/tint apply <em>only</em> to the
 *       layer; they do not participate in the base
 *       {@code renderScale}/{@code composedTint} multiplications.</li>
 * </ul>
 *
 * <h2>Reliability</h2>
 *
 * <p>Never returns {@code null}, never throws; every fault degrades to a
 * skip + WARN. Unknown modifier types (the
 * {@link org.yanbwe.modularshoot.registry.gun.UnsupportedModifier} sentinel)
 * skip silently via the {@code addModifiers} path. Unregistered plugin /
 * state ids, UUID state conditions, domain mismatches and threshold type
 * mismatches all skip + WARN through {@link StateWarnLogger} or
 * {@link ModularShoot#LOGGER}.</p>
 *
 * <h2>Dependency-injection seam</h2>
 *
 * <p>The four protected lookup methods ({@link #lookupGun},
 * {@link #lookupPlugin}, {@link #lookupTrait},
 * {@link #allStateDefsWithVisualModifiers}) are the only {@code RegistryAccess}
 * touch points. Pure-logic tests extend this class in the test source set and
 * override them to feed stubbed definitions &mdash; no MC server/clienteworthy
 * runtime is required.</p>
 */
public class VisualCompositionService {

    /** Shared singleton used by both bullet-creation call sites. */
    public static final VisualCompositionService INSTANCE = new VisualCompositionService();

    /**
     * Cached index of the state definitions that declare at least one visual
     * modifier, tagged with the definition generation it was built from.
     *
     * <p>{@code collectStateConditions} runs once per bullet created, so the
     * resolver union is indexed once per (registry instance, definition
     * generation) pair instead of being re-enumerated for every bullet. The
     * weak key is the actual datapack registry instance, which changes on
     * {@code /reload}; the generation tag covers Java API registrations,
     * provider refreshes and unregistrations that leave that instance in
     * place. Weak keys allow unload GC.</p>
     */
    private record StateVisualIndex(long definitionGeneration, List<StateDefinition> definitions) {
    }

    private final Map<Registry<StateDefinition>, StateVisualIndex> stateVisualDefsCache =
            Collections.synchronizedMap(new WeakHashMap<>());

    // ------------------------------------------------------------------
    // Dependency-injection override points (no-op defaults delegate to real
    // registry lookups; tests override them with stubbed data).
    // ------------------------------------------------------------------

    /**
     * Resolves a gun definition by id (override point for tests).
     *
     * @param ra    the runtime registry view (ignored by stubs)
     * @param gunId the gun definition id, never {@code null}
     * @return the gun definition, or empty when unregistered
     */
    protected Optional<GunDefinition> lookupGun(RegistryAccess ra, ResourceLocation gunId) {
        return GunRegistry.getGun(ra, gunId);
    }

    /**
     * Resolves a plugin definition by id (override point for tests).
     *
     * @param ra       the runtime registry view (ignored by stubs)
     * @param pluginId the plugin definition id, never {@code null}
     * @return the plugin definition, or empty when unregistered
     */
    protected Optional<PluginDefinition> lookupPlugin(RegistryAccess ra, ResourceLocation pluginId) {
        return PluginRegistry.getPlugin(ra, pluginId);
    }

    /**
     * Resolves a trait definition by id (override point for tests).
     *
     * @param ra      the runtime registry view (ignored by stubs)
     * @param traitId the trait definition id, never {@code null}
     * @return the trait definition, or empty when unregistered
     */
    protected Optional<Trait> lookupTrait(RegistryAccess ra, ResourceLocation traitId) {
        return ra.registry(ModularShootRegistries.TRAITS_KEY)
                .flatMap(reg -> reg.getOptional(traitId));
    }

    /**
     * Returns every registered state definition that declares at least one
     * {@link StateDefinition#visualModifiers()} entry (override point).
     *
     * @param ra the runtime registry view (ignored by stubs)
     * @return a stream of state definitions with non-empty visual modifiers
     */
    protected Stream<StateDefinition> allStateDefsWithVisualModifiers(RegistryAccess ra) {
        if (ra == null) {
            return Stream.empty();
        }
        Registry<StateDefinition> registry =
                ra.registry(ModularShootRegistries.STATES_KEY).orElse(null);
        if (registry == null) {
            return Stream.empty();
        }
        long generation = DefinitionGeneration.current();
        StateVisualIndex index = stateVisualDefsCache.compute(registry,
                (r, cached) -> cached != null && cached.definitionGeneration() == generation
                        ? cached
                        : new StateVisualIndex(generation,
                                StateRegistry.getAllStates(ra)
                                        .filter(def -> !def.visualModifiers().isEmpty())
                                        .toList()));
        return index.definitions().stream();
    }

    /**
     * Resolves a state definition by id (override point for tests).
     *
     * <p>Default delegates to {@link StateRegistry#getState}. Test overrides
     * consult their own in-memory map of registered states so the no-
     * {@link RegistryAccess} pure-logic path does not blow up with a
     * null-pointer when the production {@link
     * StateRegistry#getState(RegistryAccess, ResourceLocation)} would deref
     * the (absent) {@code ra}.</p>
     *
     * @param ra     the runtime registry view (ignored by stubs, may be
     *               {@code null} under test)
     * @param stateId the state definition id, never {@code null}
     * @return the matching state definition, or empty when unregistered
     */
    protected Optional<StateDefinition> lookupStateDef(
            @Nullable RegistryAccess ra, ResourceLocation stateId) {
        if (ra == null) {
            return Optional.empty();
        }
        return StateRegistry.getState(ra, stateId);
    }

    // ------------------------------------------------------------------
    // Main entry
    // ------------------------------------------------------------------

    /**
     * Composes the bullet's visual style exactly once at creation time.
     * Never returns {@code null}, never throws.
     *
     * @param ra       the runtime registry view; {@code null} only in tests
     *                 that override all four lookup points
     * @param snapshot the per-bullet frozen snapshot ({@code null} tolerated,
     *                 returns {@link ComposedBulletStyle#DEFAULT})
     * @param gunData  the firing gun's data, or {@code null} for independent
     *                 firing (no gun/plugin/state-by-gun sources)
     * @return the composed style, never {@code null}
     */
    public ComposedBulletStyle compose(
            @Nullable RegistryAccess ra,
            @Nullable BulletSnapshot snapshot,
            @Nullable GunData gunData) {
        if (snapshot == null) {
            return ComposedBulletStyle.DEFAULT;
        }
        SourceCollector sources = new SourceCollector(ra, snapshot, gunData, this);
        sources.collectAll();
        BulletStyle.Base base = sources.pickBase();
        float renderScale = computeRenderScale(sources.scaleMods);
        Vector4f composedTint = computeComposedTint(sources.tintMods);
        List<ComposedBulletStyle.LayerEntry> layers = buildLayers(sources.layerMods);
        return new ComposedBulletStyle(base, renderScale, composedTint, layers);
    }

    // ------------------------------------------------------------------
    // Compute helpers
    // ------------------------------------------------------------------

    private float computeRenderScale(List<ScaleModifier> scaleMods) {
        float product = 1.0f;
        for (ScaleModifier m : scaleMods) {
            float v = m.value();
            if (!Float.isFinite(v) || v <= 0.0f) {
                ModularShoot.LOGGER.warn(
                        "Scale modifier with non-finite or non-positive value {}; skipping", v);
                continue;
            }
            product *= v;
        }
        if (!Float.isFinite(product) || product <= 0.0f) {
            ModularShoot.LOGGER.warn(
                    "Composed renderScale underflow {}; clamping to 1.0", product);
            product = 1.0f;
        }
        return product;
    }

    private Vector4f computeComposedTint(List<TintModifier> tintMods) {
        float r = 1.0f, g = 1.0f, b = 1.0f, a = 1.0f;
        for (TintModifier t : tintMods) {
            Vector4f c = t.color();
            // Per-channel skip + WARN on negative / NaN; healthy
            // channels remain multiplied into the running product. So a
            // (negative, healthy, healthy, healthy) entry still contributes
            // its healthy channels and emits one WARN per bad channel.
            if (!Float.isFinite(c.x) || c.x < 0.0f) {
                ModularShoot.LOGGER.warn("Tint channel x {} invalid; skipping channel", c.x);
            } else {
                r *= clamp01(c.x);
            }
            if (!Float.isFinite(c.y) || c.y < 0.0f) {
                ModularShoot.LOGGER.warn("Tint channel y {} invalid; skipping channel", c.y);
            } else {
                g *= clamp01(c.y);
            }
            if (!Float.isFinite(c.z) || c.z < 0.0f) {
                ModularShoot.LOGGER.warn("Tint channel z {} invalid; skipping channel", c.z);
            } else {
                b *= clamp01(c.z);
            }
            if (!Float.isFinite(c.w) || c.w < 0.0f) {
                ModularShoot.LOGGER.warn("Tint channel w {} invalid; skipping channel", c.w);
            } else {
                a *= clamp01(c.w);
            }
        }
        return new Vector4f(clamp01(r), clamp01(g), clamp01(b), clamp01(a));
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v)) return 0.0f;
        if (v < 0.0f) return 0.0f;
        if (v > 1.0f) return 1.0f;
        return v;
    }

    private List<ComposedBulletStyle.LayerEntry> buildLayers(List<AttachLayerModifier> layerMods) {
        ImmutableList.Builder<ComposedBulletStyle.LayerEntry> builder = ImmutableList.builder();
        for (AttachLayerModifier m : layerMods) {
            Vector4f tint = m.tint() == null ? ComposedBulletStyle.WHITE_TINT : m.tint();
            Vec3 off = m.offset() == null ? Vec3.ZERO : m.offset();
            // Optional<RL> -> @Nullable RL for the wire/composed LayerEntry.
            net.minecraft.resources.ResourceLocation texture = m.texture().orElse(null);
            net.minecraft.resources.ResourceLocation model = m.model().orElse(null);
            builder.add(new ComposedBulletStyle.LayerEntry(
                    m.renderMode(), texture, model,
                    m.followRotation(), m.followScale(),
                    (float) off.x, (float) off.y, (float) off.z,
                    m.scale(),
                    new Vector4f(clamp01(tint.x), clamp01(tint.y), clamp01(tint.z), clamp01(tint.w))));
        }
        return builder.build();
    }

    // ------------------------------------------------------------------
    // Source collection
    // ------------------------------------------------------------------

    /**
     * Internal collector that walks the five source groups, accumulating
     * base candidates, top-level scale/tint modifiers and additive layer
     * modifiers. Mutates its own lists; the outer {@link #compose} method
     * reads them after {@link #collectAll()} completes.
     */
    private static final class SourceCollector {
        @Nullable private final RegistryAccess ra;
        private final BulletSnapshot snapshot;
        @Nullable private final GunData gunData;
        private final VisualCompositionService svc;

        final List<BaseCandidate> baseCands = new ArrayList<>();
        final List<ScaleModifier> scaleMods = new ArrayList<>();
        final List<TintModifier> tintMods = new ArrayList<>();
        final List<AttachLayerModifier> layerMods = new ArrayList<>();

        SourceCollector(@Nullable RegistryAccess ra, BulletSnapshot snapshot,
                        @Nullable GunData gd, VisualCompositionService svc) {
            this.ra = ra;
            this.snapshot = snapshot;
            this.gunData = gd;
            this.svc = svc;
        }

        void collectAll() {
            collectGun(0);
            collectPlugins();
            collectTraits();
            collectStateConditions();
            collectVariantOverride();
        }

        private void collectGun(int priority) {
            if (gunData == null) {
                return;
            }
            Optional<GunDefinition> gd = svc.lookupGun(ra, gunData.gunId());
            if (gd.isEmpty()) {
                return;
            }
            gd.get().bulletStyle().ifPresent(style -> {
                style.base().ifPresent(b -> baseCands.add(new BaseCandidate(b, priority, 0, false)));
                addModifiers(style.modifiers());
            });
        }

        /** 变体 bullet_style_override：base 以最高优先级参选，modifiers 照常叠加。 */
        private void collectVariantOverride() {
            BulletStyle override = snapshot.getVariantStyleOverride();
            if (override == null) {
                return;
            }
            override.base().ifPresent(b -> baseCands.add(new BaseCandidate(b, Integer.MAX_VALUE, 0, true)));
            addModifiers(override.modifiers());
        }

        private void collectPlugins() {
            if (gunData == null) {
                return;
            }
            int installIdx = 0;
            for (PluginInstance inst : gunData.installedPlugins()) {
                Optional<PluginDefinition> pd = svc.lookupPlugin(ra, inst.pluginId());
                if (pd.isEmpty()) {
                    ModularShoot.LOGGER.warn(
                            "Installed plugin id {} not found in registry; skipping its visual contributions",
                            inst.pluginId());
                    installIdx++;
                    continue;
                }
                final int priority = pd.get().visualPriorityOrFallback();
                final int capturedInstallIdx = installIdx;
                pd.get().bulletStyle().ifPresent(style -> {
                    style.base().ifPresent(b -> baseCands.add(new BaseCandidate(b, priority, capturedInstallIdx, false)));
                    addModifiers(style.modifiers());
                });
                installIdx++;
            }
        }

        private void collectTraits() {
            for (Map.Entry<ResourceLocation, Boolean> e : snapshot.getTraits().entrySet()) {
                if (!Boolean.TRUE.equals(e.getValue())) {
                    continue;
                }
                Optional<Trait> td = svc.lookupTrait(ra, e.getKey());
                if (td.isEmpty()) {
                    continue;
                }
                addModifiers(td.get().visualModifiers());
            }
        }

        private void collectStateConditions() {
            svc.allStateDefsWithVisualModifiers(ra).forEach(def -> {
                for (StateDefinition.StateVisualModifier svm : def.visualModifiers()) {
                    @Nullable Object stateValue = resolveStateValue(svm.condition());
                    if (stateValue == null) {
                        continue;
                    }
                    if (!StateConditionEvaluator.eval(svm.condition().op(), stateValue,
                            svm.condition().value())) {
                        continue;
                    }
                    addModifiers(svm.modifiers());
                }
            });
        }

        /**
         * Resolves the raw state value backing a
         * {@link StateDefinition.VisualCondition} against the per-bullet
         * (first) or per-gun state map.
         *
         * <p>Explicit {@code domain}: BULLET reads the snapshot, GUN reads
         * the gun-data state map, PLAYER is unsupported &rarr;
         * {@code null} + WARN. Implicit (empty {@code domain}): per-bullet
         * then per-gun, falling back to the registered default value when
         * neither holds a stored value.</p>
         *
         * @param cond the condition to evaluate
         * @return the resolved raw state value, or {@code null} on
         *         unregistered id / domain mismatch / unsupported player
         *         domain
         */
        private @Nullable Object resolveStateValue(StateDefinition.VisualCondition cond) {
            Optional<StateDefinition> def = svc.lookupStateDef(ra, cond.state());
            if (def.isEmpty()) {
                StateWarnLogger.warnUnregistered(cond.state());
                return null;
            }
            Optional<StateDomain> explicitDomain = cond.domain();
            @Nullable Object perBullet = snapshot.getState(cond.state());
            @Nullable Object perGun = gunData == null ? null : gunData.getStateValue(cond.state(), ra);
            if (explicitDomain.isPresent()) {
                return switch (explicitDomain.get()) {
                    case BULLET -> perBullet != null ? perBullet : def.get().defaultValue();
                    case GUN -> perGun != null ? perGun : def.get().defaultValue();
                    case PLAYER -> {
                        StateWarnLogger.warnDomainMismatch(cond.state(),
                                StateDomain.BULLET, StateDomain.PLAYER);
                        yield null;
                    }
                };
            }
            // absent domain -> per-bullet first, then per-gun, else default
            if (perBullet != null) {
                return perBullet;
            }
            if (perGun != null) {
                return perGun;
            }
            return def.get().defaultValue();
        }

        /**
         * Routes a list of modifiers from one source into the per-type
         * buckets. Unknown modifier types (the {@code UnsupportedModifier}
         * sentinel emitted by the {@link Modifier#CODEC} for an unrecognised
         * {@code "type"} field) skip + WARN here, never reaching the composed
         * result.
         *
         * @param mods the modifier list to route (may be empty, never null)
         */
        private void addModifiers(List<Modifier> mods) {
            for (Modifier m : mods) {
                if (m instanceof ScaleModifier s) {
                    scaleMods.add(s);
                } else if (m instanceof TintModifier t) {
                    tintMods.add(t);
                } else if (m instanceof AttachLayerModifier l) {
                    layerMods.add(l);
                } else {
                    // UnsupportedModifier sentinel, or future-proof name
                    ModularShoot.LOGGER.warn("Unknown modifier type {}; skipping", m.type());
                }
            }
        }

        /**
         * Picks the winning base candidate: a {@code variantOverride} flag
         * outranks priority/install order,
         * then highest priority, then higher install index (later-installed)
         * at equal priority. Empty list &rarr;
         * {@link ComposedBulletStyle#FALLBACK_BASE}.
         *
         * @return the winning base, never {@code null}
         */
        BulletStyle.Base pickBase() {
            if (baseCands.isEmpty()) {
                return ComposedBulletStyle.FALLBACK_BASE;
            }
            BaseCandidate winner = baseCands.get(0);
            for (BaseCandidate c : baseCands) {
                if (c.variantOverride() != winner.variantOverride()
                        ? c.variantOverride()
                        : c.priority() > winner.priority()
                                || (c.priority() == winner.priority() && c.installIdx() > winner.installIdx())) {
                    winner = c;
                }
            }
            return winner.base;
        }

        private record BaseCandidate(
                BulletStyle.Base base, int priority, int installIdx, boolean variantOverride) {
        }
    }
}