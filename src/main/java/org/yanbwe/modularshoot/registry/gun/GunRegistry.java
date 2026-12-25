package org.yanbwe.modularshoot.registry.gun;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.DefinitionSource;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.ResolvedDefinition;
import org.yanbwe.modularshoot.util.GunRecognition;

/**
 * Query, factory and registration API for the {@code modularshoot:guns}
 * dynamic registry.
 *
 * <p>The datapack source is the dynamic registry registered via NeoForge's
 * {@code DataPackRegistryEvent} (see {@link ModularShootRegistries#GUNS_KEY}).
 * It is populated from datapack JSONs when a world is loaded and synced to
 * clients on connect; the datapack source is <strong>empty on the main
 * menu</strong>. Java API and snapshot provider
 * definitions live in the resolver instead, so they are queryable whenever a
 * {@link RegistryAccess} is supplied. Every query method takes a
 * {@link RegistryAccess} (or a {@link Level} that provides one) so the caller
 * supplies the correct runtime view for the datapack source.</p>
 *
 * <p>This class is the gun-facing facade of
 * {@link org.yanbwe.modularshoot.registry.DefinitionResolver}. Three sources
 * contribute gun definitions:
 * <ul>
 *   <li><b>Datapack JSON</b> &mdash; entries loaded from
 *       {@code data/<namespace>/modularshoot/guns/<id>.json} during world
 *       load or {@code /reload}. Handled automatically by NeoForge's
 *       {@code DataPackRegistryEvent}; the dynamic registry stays the
 *       datapack backing store.</li>
 *   <li><b>Java API</b> &mdash; entries registered programmatically via
 *       {@link #registerGun} during mod initialisation. Java-API-registered
 *       ids take priority over provider and datapack entries with the same
 *       id; the framework's {@link RegistrationCoordinator} tracks each
 *       claimed id until its final registration handle is unregistered.</li>
 *   <li><b>Providers</b> &mdash; definitions supplied through
 *       {@link #registerGunDefinitionProvider}. Every provider supplies one
 *       enumerable snapshot through
 *       {@link GunDefinitionProvider#getDefinitions()}; the map is copied at
 *       registration, can be refreshed through its
 *       {@link org.yanbwe.modularshoot.registry.RegistrationHandle}, is
 *       enumerated by {@link #getAllGunIds} and takes part in conflict
 *       reporting. There is no query-time definition provider mode.</li>
 * </ul>
 *
 * <p><b>Precedence</b> for one id is {@code JAVA_API > PROVIDER > DATAPACK}.
 * Within one source the later registration wins. Every override that decides
 * the winning definition is recorded as a {@code WARN} conflict in
 * {@link org.yanbwe.modularshoot.datapack.ValidationReport#global()}; a
 * provider definition is never silently shadowed by a datapack entry.</p>
 *
 * <p>Java-API and provider registrations survive {@code /reload} because
 * they are not part of the per-world datapack registry instance. Each
 * mutation advances
 * {@link org.yanbwe.modularshoot.registry.DefinitionGeneration}.</p>
 *
 * <p>Because the datapack registry is frozen after world load, Java API and
 * provider definitions are kept in the resolver and merged with the datapack
 * registry on every query. From the caller's perspective all sources share one
 * logical registry. Java API and provider entries survive {@code /reload}
 * because they are not part of the per-world datapack registry instance.</p>
 *
 * <p>The deprecated {@link #createGunStack(ResourceLocation)} and
 * {@link #createGunStack(ResourceLocation, UUID)} factories do
 * <strong>not</strong> query any definition and do not write
 * {@code ATTRIBUTE_MODIFIERS}; they are safe before a world is loaded (e.g.
 * for creative tabs) but require the caller to apply modifiers afterwards.
 * The {@link #createGunStack(ResourceLocation, RegistryAccess)} and
 * {@link #createGunStack(ResourceLocation, UUID, RegistryAccess)} overloads
 * resolve the definition through {@link DefinitionResolver} (datapack, Java API
 * or snapshot provider) and call {@link AttributeModifierService#applyModifiers}.
 * For {@code attribute_mount = item} they write the
 * {@code ATTRIBUTE_MODIFIERS} component; for
 * {@code attribute_mount = player} they set it to
 * {@code ItemAttributeModifiers.EMPTY}, because mounting responsibility is
 * transferred to the declaring side. Callers that need item-side modifiers
 * should first query
 * {@link org.yanbwe.modularshoot.api.ModularShootAPI#getAttributeMount}.</p>
 *
 * <p>All methods are static utility methods; the class is not instantiable.</p>
 */
public final class GunRegistry {
    /** Resolver kind backing every gun query and enumeration of this class. */
    private static final DefinitionResolver.Kind<GunDefinition> KIND = DefinitionResolver.GUNS;

    private GunRegistry() {
    }

    // ---- Java API registration ------------------------------------------

    /**
     * Registers a gun definition via the Java API.
     *
     * <p>Must be called during mod initialisation (before datapack loading
     * begins, i.e. in the mod constructor or
     * {@code FMLCommonSetupEvent}). Registration marks the id with
     * {@link RegistrationCoordinator#markJavaApiRegistered}; the claim is
     * released when the final handle for the id is unregistered. The
     * definition takes priority over provider and datapack entries with the
     * same id and every override is reported as a {@code WARN} conflict in
     * {@link org.yanbwe.modularshoot.datapack.ValidationReport#global()}.</p>
     *
     * <p>Java-API-registered entries are kept in the resolver and survive
     * {@code /reload} because they are not part of the per-world datapack
     * registry instance.</p>
     *
     * <p>Re-registering the same id replaces the previous definition: the
     * earlier handle becomes inactive and the generation advances.</p>
     *
     * @param gunId      the gun definition id, e.g.
     *                   {@code modularshoot:sniper_rifle}; must not be
     *                   {@code null}
     * @param definition the gun definition; must not be {@code null}
     * @return a registration handle; {@code unregister()} removes the
     *         definition and advances the generation, repeated calls are
     *         no-ops
     */
    public static RegistrationHandle registerGun(ResourceLocation gunId, GunDefinition definition) {
        Objects.requireNonNull(gunId, "gunId");
        Objects.requireNonNull(definition, "definition");
        RegistrationHandle handle = DefinitionResolver.registerJavaApi(KIND, gunId, definition);
        RegistrationCoordinator.markJavaApiRegistered(ModularShootRegistries.GUNS_KEY, gunId);
        return handle;
    }

    /**
     * Returns an unmodifiable snapshot of all gun definitions registered
     * via the Java API.
     *
     * <p>This is a read-only view of the Java API source; it does
     * <strong>not</strong> include provider or datapack entries.</p>
     *
     * @return an unmodifiable map of Java-API-registered gun ids to
     *         definitions; empty when no guns have been registered via the
     *         Java API
     */
    public static Map<ResourceLocation, GunDefinition> getJavaApiRegisteredGuns() {
        return DefinitionResolver.getJavaApiDefinitions(KIND);
    }

    /**
     * Registers a gun definition provider.
     *
     * <p>{@link GunDefinitionProvider#getDefinitions()} is the sole provider
     * contract: its definitions are copied now and re-read only by
     * {@code RegistrationHandle.refresh()}. Providers are enumerable, part of
     * the {@code PROVIDER} source and take part in conflict reporting;
     * Java-API definitions always win, and among providers the one registered
     * last wins. Registration is process-wide and survives {@code /reload}.
     * There is no query-time definition provider mode.</p>
     *
     * @param provider the provider to register; must not be {@code null}
     * @return a registration handle; {@code unregister()} removes the
     *         provider and advances the generation, {@code refresh()}
     *         re-reads the provider's snapshot
     */
    public static RegistrationHandle registerGunDefinitionProvider(GunDefinitionProvider provider) {
        Objects.requireNonNull(provider, "provider");
        return DefinitionResolver.registerProvider(KIND, provider, provider::getDefinitions);
    }

    /**
     * Returns an unmodifiable snapshot of all registered gun definition
     * providers, in registration order.
     *
     * <p>Read-only view for testing and debugging; the returned list is a
     * snapshot, not a live view.</p>
     *
     * @return an unmodifiable list of the registered providers; empty when
     *         none have been registered
     */
    public static List<GunDefinitionProvider> getGunDefinitionProviders() {
        return DefinitionResolver.getProviderOrigins(KIND).stream()
                .filter(GunDefinitionProvider.class::isInstance)
                .map(GunDefinitionProvider.class::cast)
                .toList();
    }

    // ---- Query methods --------------------------------------------------

    /**
     * Looks up a gun definition by id in the {@code modularshoot:guns}
     * definition space.
     *
     * <p>Resolution order is {@code JAVA_API > PROVIDER > DATAPACK}; within
     * the provider source the provider registered last wins. A provider
     * definition overrides a datapack entry with the same id and the
     * override is recorded as a {@code WARN} conflict; it is never silently
     * shadowed by the datapack entry.</p>
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param gunId          the gun definition id, e.g.
     *                       {@code modularshoot:sniper_rifle}
     * @return the matching {@link GunDefinition}, or {@code Optional.empty()}
     *         when the registry is absent and no other source knows the id
     */
    public static Optional<GunDefinition> getGun(RegistryAccess registryAccess, ResourceLocation gunId) {
        return DefinitionResolver.get(registryAccess, KIND, gunId);
    }

    /**
     * Looks up a gun definition together with the source that supplied it.
     *
     * @param registryAccess the runtime registry view (from a loaded world)
     * @param gunId          the gun definition id
     * @return the resolved definition with its {@link DefinitionSource}, or
     *         empty when no source knows the id
     */
    public static Optional<ResolvedDefinition<GunDefinition>> getGunDefinition(
            RegistryAccess registryAccess, ResourceLocation gunId) {
        return DefinitionResolver.resolve(registryAccess, KIND, gunId);
    }

    /**
     * Looks up a gun definition from one source only.
     *
     * @param registryAccess the runtime registry view
     * @param gunId          the gun definition id
     * @param source         the source to read from
     * @return the definition supplied by that source, or empty
     */
    public static Optional<GunDefinition> getGun(
            RegistryAccess registryAccess, ResourceLocation gunId, DefinitionSource source) {
        return DefinitionResolver.get(registryAccess, KIND, gunId, source);
    }

    /**
     * Convenience overload that derives the registry view from a {@link Level}.
     *
     * @param level  the world providing the {@link RegistryAccess}
     * @param gunId  the gun definition id
     * @return the matching {@link GunDefinition}, or {@code Optional.empty()}
     *         when the id is not registered
     */
    public static Optional<GunDefinition> getGun(Level level, ResourceLocation gunId) {
        return getGun(level.registryAccess(), gunId);
    }

    /**
     * Returns every known gun id: the union of datapack, Java API and
     * provider ids. When the same id appears in several sources it is
     * included once.
     *
     * <p>Every registered provider contributes the ids of its current
     * snapshot; there is no query-time provider mode. Use
     * {@link #getAllGunIds(RegistryAccess, DefinitionSource)} with
     * {@link DefinitionSource#PROVIDER} to enumerate only provider ids.</p>
     *
     * @param registryAccess the runtime registry view
     * @return an unmodifiable set of all gun ids; an empty set when the
     *         registry is absent and no other source knows any id
     */
    public static Set<ResourceLocation> getAllGunIds(RegistryAccess registryAccess) {
        return DefinitionResolver.getAllIds(registryAccess, KIND);
    }

    /**
     * Returns the gun ids contributed by one source only.
     *
     * @param registryAccess the runtime registry view (used for
     *                       {@link DefinitionSource#DATAPACK})
     * @param source         the source to enumerate
     * @return an unmodifiable set of ids from that source
     */
    public static Set<ResourceLocation> getAllGunIds(
            RegistryAccess registryAccess, DefinitionSource source) {
        return DefinitionResolver.getAllIds(registryAccess, KIND, source);
    }

    /**
     * Creates a gun {@link ItemStack} for the given gun id with a freshly
     * generated random instance uuid and the {@code ATTRIBUTE_MODIFIERS}
     * component handled according to the resolved gun definition.
     *
     * <p>This overload queries the registry to look up the
     * {@link GunDefinition} and, when found, calls
     * {@link AttributeModifierService#applyModifiers}. For an item-mounted gun
     * the resulting stack has non-zero base stats (fire_rate, hit_damage,
     * etc.). For a player-mounted gun
     * ({@code attribute_mount = player}) the framework sets
     * {@code ATTRIBUTE_MODIFIERS} to {@code ItemAttributeModifiers.EMPTY};
     * attribute mounting is the declaring side's responsibility. Callers that
     * need item-side modifiers should first query
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#getAttributeMount}.</p>
     *
     * <p>When the definition cannot be resolved (e.g. the id is not yet
     * registered in the supplied registry view), the stack is created with
     * {@code gun_data} but <strong>without</strong> the
     * {@code ATTRIBUTE_MODIFIERS} component; the caller must then call
     * {@link AttributeModifierService#refreshModifiers} once the definition is
     * available.</p>
     *
     * @param gunId          the gun definition id to bind to the stack
     * @param registryAccess the runtime registry view used to resolve the
     *                       gun definition and apply attribute modifiers
     * @return a new {@link ItemStack} with {@code gun_data} set; when the
     *         definition was found, {@code ATTRIBUTE_MODIFIERS} is written
     *         (computed for item mount, or {@code EMPTY} for player mount)
     */
    public static ItemStack createGunStack(ResourceLocation gunId, RegistryAccess registryAccess) {
        return createGunStack(gunId, UUID.randomUUID(), registryAccess);
    }

    /**
     * Creates a gun {@link ItemStack} for the given gun id with a caller
     * supplied instance uuid and the {@code ATTRIBUTE_MODIFIERS} component
     * handled according to the resolved gun definition.
     *
     * <p>Intended for tests or other scenarios that require deterministic
     * uuids. Prefer
     * {@link #createGunStack(ResourceLocation, RegistryAccess)} for general
     * use.</p>
     *
     * <p>When the gun definition can be resolved from the supplied
     * {@link RegistryAccess}, {@link AttributeModifierService#applyModifiers}
     * is called to write the item-side modifiers for an item-mounted gun, or
     * {@code ItemAttributeModifiers.EMPTY} for a player-mounted gun. When the
     * definition is absent the stack is created without the
     * {@code ATTRIBUTE_MODIFIERS} component; the caller must then call
     * {@link AttributeModifierService#refreshModifiers} later. Callers that
     * need item-side modifiers should first query
     * {@link org.yanbwe.modularshoot.api.ModularShootAPI#getAttributeMount}.</p>
     *
     * @param gunId          the gun definition id to bind to the stack
     * @param instanceUuid   the per-stack instance uuid
     * @param registryAccess the runtime registry view used to resolve the
     *                       gun definition and apply attribute modifiers
     * @return a new {@link ItemStack} with {@code gun_data} set; when the
     *         definition was found, {@code ATTRIBUTE_MODIFIERS} is written
     *         (computed for item mount, or {@code EMPTY} for player mount)
     */
    public static ItemStack createGunStack(
            ResourceLocation gunId, UUID instanceUuid, RegistryAccess registryAccess) {
        ItemStack stack = createGunStack(gunId, instanceUuid);
        Optional<GunDefinition> gunDef = getGun(registryAccess, gunId);
        if (gunDef.isPresent()) {
            AttributeModifierService.applyModifiers(stack, gunDef.get(), registryAccess);
        }
        return stack;
    }

    /**
     * Creates a gun {@link ItemStack} for the given gun id with a freshly
     * generated random instance uuid.
     *
     * <p>The stack is backed by the framework {@code modularshoot:gun} item
     * and carries a {@link GunData} component identifying the gun definition.
     * No registry lookup is performed, so this is safe to call before a world
     * is loaded (e.g. for creative tabs).</p>
     *
     * <p><strong>This method does NOT write the {@code ATTRIBUTE_MODIFIERS}
     * component.</strong> The resulting stack has the vanilla base of
     * {@code 0} for every attribute, which means {@code fire_rate = 0} and
     * the gun cannot fire until modifiers are applied. Callers MUST either:
     * <ul>
     *   <li>use {@link #createGunStack(ResourceLocation, RegistryAccess)}
     *       instead, which populates the component when the definition is
     *       resolvable; or</li>
     *   <li>call {@link AttributeModifierService#refreshModifiers} (or
     *       {@link AttributeModifierService#applyModifiers}) afterwards with
     *       a valid {@link RegistryAccess}.</li>
     * </ul>
     * Failing to do so yields a gun with zero stats.
     *
     * @param gunId the gun definition id to bind to the stack
     * @return a new {@link ItemStack} with {@code gun_data} set but
     *         <strong>without</strong> {@code ATTRIBUTE_MODIFIERS}
     * @deprecated Use {@link #createGunStack(ResourceLocation, RegistryAccess)}
     *             to obtain a gun stack with item-side attribute modifiers
     *             handled according to its {@code AttributeMount}, avoiding the
     *             fire_rate=0 pitfall for item-mounted third-party callers.
     */
    @Deprecated
    public static ItemStack createGunStack(ResourceLocation gunId) {
        return createGunStack(gunId, UUID.randomUUID());
    }

    /**
     * Creates a gun {@link ItemStack} for the given gun id with a caller
     * supplied instance uuid.
     *
     * <p>Intended for tests or other scenarios that require deterministic
     * uuids. Prefer {@link #createGunStack(ResourceLocation)} for general
     * use.</p>
     *
     * <p><strong>This method does NOT write the {@code ATTRIBUTE_MODIFIERS}
     * component.</strong> See {@link #createGunStack(ResourceLocation)} for
     * the full contract and the required follow-up call. Use
     * {@link #createGunStack(ResourceLocation, UUID, RegistryAccess)} when a
     * {@link RegistryAccess} is available.</p>
     *
     * @param gunId       the gun definition id to bind to the stack
     * @param instanceUuid the per-stack instance uuid
     * @return a new {@link ItemStack} with {@code gun_data} set but
     *         <strong>without</strong> {@code ATTRIBUTE_MODIFIERS}
     * @deprecated Use
     *             {@link #createGunStack(ResourceLocation, UUID, RegistryAccess)}
     *             to obtain a gun stack with item-side attribute modifiers
     *             handled according to its {@code AttributeMount}.
     */
    @Deprecated
    public static ItemStack createGunStack(ResourceLocation gunId, UUID instanceUuid) {
        ItemStack stack = new ItemStack(ModularShootItems.GUN_ITEM.get());
        stack.set(ModularShootDataComponents.GUN_DATA.get(), GunData.create(gunId, instanceUuid));
        return stack;
    }

    // ---- Lazy attachment for bound guns ---------------------------------

    /**
     * Lazily attaches a fresh {@link GunData} to a stack that is recognized
     * as a gun by the binding channel.
     *
     * <p>Bound guns (items whose id is mapped to a gun via the
     * {@code modularshoot:gun_items} binding table) enter the world without a
     * {@code gun_data} component; this method is the server-side lazy
     * attachment entry point that attaches one on demand so the stack becomes
     * fully isomorphic with a native {@code modularshoot:gun} stack.</p>
     *
     * <p><b>No-op contract:</b></p>
     * <ul>
     *   <li>the stack is empty &mdash; returned untouched (a
     *       {@code gun_data} component must never be attached to an empty
     *       stack);</li>
     *   <li>{@link org.yanbwe.modularshoot.api.ModularShootAPI#resolveGunId} returns empty for the stack
     *       (not a gun via either channel) &mdash; returned untouched;</li>
     *   <li>the stack already carries {@code gun_data} &mdash; idempotent:
     *       the existing component (uuid, plugins, version) is left exactly
     *       as-is.</li>
     * </ul>
     *
     * <p>The attached component is a fresh {@link GunData#create} instance:
     * empty plugin list, {@code modifierVersion} 0 and a new random instance
     * uuid &mdash; structurally identical to a freshly created native gun.
     * The gun definition's attribute modifiers are applied onto the stack right
     * after attachment (same as {@link #createGunStack}): for item-mounted guns
     * the {@code ATTRIBUTE_MODIFIERS} component is written; for player-mounted
     * guns it is set to {@code ItemAttributeModifiers.EMPTY} and mounting
     * responsibility is transferred to the declaring side. Without the item-side
     * component an item-mounted bound gun's stats read as 0 and the fire-rate
     * gate rejects every shot, so it would be inert until a plugin install
     * happened to trigger a modifier refresh.</p>
     *
     * <p>Being part of the item's synced data, the component reaches clients
     * through the regular item sync (≤ 1 tick) with no extra packet.</p>
     *
     * <p><strong>Server-only.</strong> The primary call path is the server-side
     * tick channel ({@link org.yanbwe.modularshoot.registry.binding.BoundGunAttachHandler},
     *); the client has no such path and must never
     * attach components on its own &mdash; it always receives them via item
     * sync.</p>
     *
     * @param stack  the stack to lazily attach {@code gun_data} to; may be empty
     * @param access the runtime registry view used to resolve the binding
     *               channel; must not be {@code null}
     */
    public static void ensureGunData(ItemStack stack, RegistryAccess access) {
        Objects.requireNonNull(stack, "stack");
        Objects.requireNonNull(access, "access");
        if (stack.isEmpty()) {
            return;
        }
        // 已附加组件 → 幂等早退。组件检查必须先于 resolveGunId：后者对
        // 无组件物品会走绑定表查询（尽管现在是 O(1) 反向索引），背包扫描
        // 中绝大多数槽位是普通物品，先查组件可完全跳过该路径。
        if (stack.has(ModularShootDataComponents.GUN_DATA.get())) {
            return;
        }
        Optional<ResourceLocation> gunId = GunRecognition.resolveGunId(stack, access);
        if (gunId.isEmpty()) {
            return;
        }
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                GunData.create(gunId.get(), UUID.randomUUID()));
        // 附加后立即按枪械定义挂载属性修饰符（与 createGunStack 一致）：item mount
        // 写入 ATTRIBUTE_MODIFIERS，player mount 写 EMPTY 并将挂载责任交给声明方。
        // item mount 若缺失该组件则 fire_rate=0 无法射击、属性栏全 0
        
        getGun(access, gunId.get()).ifPresent(def ->
                AttributeModifierService.applyModifiers(stack, def, access));
    }
}
