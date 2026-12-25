package org.yanbwe.modularshoot.shooting;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.api.BulletHandle;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.CreationCoordinator;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.GunModifierFreshness;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.damage.ModularShootDamageTypes;
import org.yanbwe.modularshoot.degradation.GunDegradationHandler;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.plugin.TraitMergeService;
import org.yanbwe.modularshoot.network.GunSyncService;
import org.yanbwe.modularshoot.network.ShootAnimSyncService;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.GunSounds;
import org.yanbwe.modularshoot.variant.VariantPoolService;

/**
 * Server-side shooting engine orchestrator.
 *
 * <p>Called by {@link ShootPacketHandler} after the fire-rate gate and
 * modifier-version anti-cheat have passed. This class implements the remaining
 * seven steps of the single-shot timeline:</p>
 * <ol start="3">
 *   <li><b>ShootPredicate</b> — runs every registered
 *       {@link ShootPredicate}; the first failure aborts the shot and shows
 *       the reason on the player's action bar.</li>
 *   <li><b>PreShootEvent</b> — fires a cancelable {@link PreShootEvent}; a
 *       canceled event aborts the shot without consuming the fire-rate
 *       cooldown.</li>
 *   <li><b>Attribute snapshot</b> — reads the final values of all ten
 *       framework attributes from the player, each resolved through its
 *       {@code attribute_meta} entry's {@code binds} target (逻辑属性 id →
 *       binds 目标原版属性 → 实体最终值), reads the gun's inherent boolean
 *       traits, resolves the damage type (per-gun state preset or framework
 *       default), and freezes everything into a {@link BulletSnapshot}.</li>
 *   <li><b>Spread per pellet</b> — for every pellet, derives an independent
 *       bullet direction from the player's server-side look angle and
 *       applies elliptical spread via {@link SpreadCalculator} (每颗独立
 *       采样，天然形成霰弹分布). The client's direction is never trusted.</li>
 *   <li><b>Register bullets</b> — registers one bullet per pellet at the
 *       player's eye position with the per-dimension {@link org.yanbwe.modularshoot.bullet.BulletManager},
 *       then marks each as created this tick so the tick-end sync sends a
 *       full packet even if the bullet is removed by collision in the same
 *       Pre step.</li>
 *   <li><b>Sound</b> — plays the gun's {@code shoot} sound slot at the
 *       shooter's position, if the gun definition defines one.</li>
 *   <li><b>PostShootEvent</b> — fires a non-cancelable
 *       {@link PostShootEvent} carrying every pellet's live
 *       {@link BulletRecord}.</li>
 * </ol>
 *
 * <p>Each step is a short-circuit guard: the first failure aborts the entire
 * shot. The class is not instantiable; all methods are static. Every method is
 * kept under 50 lines per the project code-quality standard.</p>
 *
 * <p><b>Trait merge:</b> the snapshot's traits are computed by
 * {@link org.yanbwe.modularshoot.plugin.TraitMergeService#computeTraits},
 * which merges the gun's inherent traits with all installed plugin traits
 * using this rule: plugins sorted by priority ascending,
 * then the gun's inherent traits override the final result.</p>
 */
public final class ShootingEngine {

    private ShootingEngine() {
    }

    // --- Attribute id constants (derived from the registered DeferredHolders) ---

    private static final ResourceLocation HIT_DAMAGE_ID =
            ModularShootAttributes.HIT_DAMAGE.getKey().location();
    private static final ResourceLocation FIRE_RATE_ID =
            ModularShootAttributes.FIRE_RATE.getKey().location();
    private static final ResourceLocation RANGE_ID =
            ModularShootAttributes.RANGE.getKey().location();
    private static final ResourceLocation ACCURACY_YAW_ID =
            ModularShootAttributes.ACCURACY_YAW.getKey().location();
    private static final ResourceLocation ACCURACY_PITCH_ID =
            ModularShootAttributes.ACCURACY_PITCH.getKey().location();
    private static final ResourceLocation ENTITY_PENETRATION_ID =
            ModularShootAttributes.ENTITY_PENETRATION.getKey().location();
    private static final ResourceLocation BULLET_SPEED_ID =
            ModularShootAttributes.BULLET_SPEED.getKey().location();
    private static final ResourceLocation BULLET_SIZE_ID =
            ModularShootAttributes.BULLET_SIZE.getKey().location();
    private static final ResourceLocation BLOCK_PENETRATION_ID =
            ModularShootAttributes.BLOCK_PENETRATION.getKey().location();
    private static final ResourceLocation PELLET_COUNT_ID =
            ModularShootAttributes.PELLET_COUNT.getKey().location();
    /** 单发弹丸数上限；超限 clamp + WARN。 */
    private static final int MAX_PELLETS = 32;

    /**
     * Reserved ammo-damage-type preset state id.
     *
     * <p>The framework pre-registers <strong>zero</strong> states; this id is a
     * convention that upper-layer mods register themselves (STRING type, gun
     * domain). Reads therefore go through the typed state accessor
     * ({@link GunData#getStateValue}) instead of raw tag access: the backing
     * tag stores each entry as a {@code {type, value}} compound, so a raw
     * {@code CompoundTag.getString} would always see {@code ""}.</p>
     */
    private static final ResourceLocation AMMO_DAMAGE_TYPE_STATE_ID =
            ResourceLocation.parse("modularshoot:ammo_damage_type");

    /** Sound slot name for the shoot sound. */
    private static final String SHOOT_SOUND_SLOT = "shoot";

    /** Default shoot sound volume. */
    private static final float SHOOT_VOLUME = 1.0f;

    /** Default shoot sound pitch. */
    private static final float SHOOT_PITCH = 1.0f;

    // --- Entry point -----------------------------------------------------

    /**
     * Main entry point of the server-side shooting hot path: orchestrates
     * shooting steps 3-9 for a single shot, reusing the gun definition and
     * {@code fire_rate} value already resolved by the caller.
     *
     * <p>Called by {@link ShootPacketHandler} after the fire-rate gate and
     * anti-cheat checks have passed. The {@link GunDefinition} for
     * {@code gunData.gunId()} is resolved <b>exactly once</b> here via
     * {@link #lookupGunDefinition} and passed onward to
     * {@link TraitMergeService#computeTraits} and
     * {@link VariantPoolService#buildPool} (whose assembly reuses
     * {@code gunDefinition} without a second {@code guns} registry query), so
     * a single shot never resolves the same definition twice. The
     * {@code fireRate} was already resolved by
     * {@link ShootPacketHandler}'s fire-rate gate and is forwarded into the
     * snapshot instead of being re-read from the attribute chain.</p>
     *
     * @param player   the shooting server player; must not be {@code null}
     * @param gunData  the gun data of the main-hand gun; must not be {@code null}
     * @param fireRate the final {@code fire_rate} value already resolved by
     *                 the fire-rate gate
     */
    public static void fire(ServerPlayer player, GunData gunData, double fireRate) {
        ItemStack gunStack = player.getMainHandItem();
        RegistryAccess registryAccess = player.registryAccess();
        // Early degradation check: if the gun definition is missing, silently
        // cancel the shot with a rate-limited WARN.
        // The definition is resolved once here and reused below; the degraded
        // branch no longer re-resolves it. This runs before predicates and
        // PreShootEvent so that a degraded gun never fires, never triggers
        // predicate side-effects, and never fires events that listeners might
        // expect to be paired with a bullet.
        GunDefinition gunDefinition =
                lookupGunDefinition(registryAccess, gunData.gunId()).orElse(null);
        if (GunDegradationHandler.shouldSilenceShoot(player, gunStack, registryAccess, gunDefinition)) {
            return;
        }
        // Refresh generation-bound attribute modifiers before any attribute is
        // read. A gun refreshed here (direct engine callers) must use the new
        // modifierVersion and the new fire rate for this very shot; the refreshed
        // item modifiers are re-applied to the shooter immediately.
        if (!GunModifierFreshness.isFresh(gunData)) {
            ItemStack beforeRefresh = gunStack.copy();
            if (GunModifierFreshness.ensureGunModifiersFresh(gunStack, registryAccess)) {
                GunModifierFreshness.reapplyEquipmentModifiers(player, EquipmentSlot.MAINHAND, beforeRefresh, gunStack);
                GunData refreshed = gunStack.get(ModularShootDataComponents.GUN_DATA.get());
                if (refreshed != null) {
                    gunData = refreshed;
                }
                fireRate = AttributeResolver.readFinalValue(player, FIRE_RATE_ID, registryAccess);
                GunSyncService.syncToPlayer(player);
            }
        }
        final GunData shotData = gunData;
        final double shotFireRate = fireRate;
        final GunDefinition shotDefinition = gunDefinition;
        new ShootingEnginePlan() {
            private ShootDecision decision;
            private BulletSnapshot snapshot;

            @Override
            protected ShootDecision evaluatePredicates() {
                decision = ShootPredicateRegistry.testAll(player, gunStack);
                return decision;
            }

            @Override
            protected void onPredicateDenied(String reason) {
                showPredicateDenial(player, reason);
            }

            @Override
            protected void prepareShot() {
                snapshot = buildSnapshot(player, gunStack, shotData, registryAccess, shotDefinition, shotFireRate);
            }

            @Override
            protected VariantPoolService.PoolBuild buildPool() {
                return VariantPoolService.buildPool(registryAccess, shotDefinition, shotData);
            }

            @Override
            protected boolean isReady() {
                MinecraftServer server = player.getServer();
                if (server == null) {
                    return false;
                }
                currentTick = server.getTickCount();
                return FireRateController.isReady(currentTick,
                        FireRateController.lastShootTick(player.getUUID(), shotData.gunId()), shotFireRate);
            }

            @Override
            protected FireRateController.CommitToken commit() {
                return FireRateController.commit(player.getUUID(), shotData.gunId(), currentTick);
            }

            @Override
            protected boolean postPreShootEvent() {
                PreShootEvent event = new PreShootEvent(player, gunStack);
                NeoForge.EVENT_BUS.post(event);
                return event.isCanceled();
            }

            @Override
            protected List<BulletRecord> registerPellets(VariantPoolService.PoolBuild pool) {
                return ShootingEngine.registerPellets(player, gunStack, snapshot, shotData, shotDefinition, pool);
            }

            @Override
            protected void afterShotFired(List<BulletRecord> records) {
                playShootSound(player, shotDefinition);
                ShootAnimSyncService.getInstance().onShootFired(player);
                firePostShootEvent(player, gunStack, records);
            }

            @Override
            protected void runPostActions(List<BulletRecord> records) {
                runPostShootActions(player, gunStack, records, decision.postActions());
            }
        }.run("shoot_plan:" + player.getUUID() + ":" + shotData.gunId(),
                "Shot plan failed while building the variant pool; shot aborted without consuming cooldown"
                        + " (player=" + player.getName().getString() + ", gun=" + shotData.gunId() + ")");
    }

    /**
     * Single gun-definition lookup seam for the shooting hot path.
     *
     * <p>{@link #fire} resolves the {@link GunDefinition} for a shot through
     * exactly this method — nowhere else — so the "one gun-registry lookup per
     * shot" invariant is a single, assertable call site. Do not inline a second
     * {@link GunRegistry#getGun} call into {@code fire}: the structural test
     * {@code ShootingEngineHotPathTest} verifies that {@code fire} invokes this
     * seam once and never re-queries the gun registry directly.</p>
     *
     * @param registryAccess the runtime registry view
     * @param gunId          the gun definition id to resolve
     * @return the resolved definition, or {@code Optional.empty()} when absent
     */
    static Optional<GunDefinition> lookupGunDefinition(RegistryAccess registryAccess, ResourceLocation gunId) {
        return GunRegistry.getGun(registryAccess, gunId);
    }

    // --- Step 3: ShootPredicate ------------------------------------------

    /**
     * Shows a predicate denial on the player's action bar.
     *
     * <p>An empty reason falls back to the generic
     * {@code modularshoot.shoot.error.predicate} message. A reason prefixed with
     * {@code lang:} is treated as a translation key so predicate registrants can
     * return localised reasons; any other reason is shown verbatim.</p>
     *
     * @param player the shooting player
     * @param reason the denial reason returned by the predicate, possibly empty
     */
    private static void showPredicateDenial(ServerPlayer player, String reason) {
        Component message;
        if (reason == null || reason.isEmpty()) {
            message = Component.translatable("modularshoot.shoot.error.predicate");
        } else if (reason.startsWith("lang:")) {
            message = Component.translatable(reason.substring("lang:".length()));
        } else {
            message = Component.literal(reason);
        }
        player.displayClientMessage(message, true);
    }

    /**
     * Runs the {@link PostShootAction}s collected from allowing predicates, in
     * registration order, after the shot was successfully fired.
     *
     * <p>Each action is invoked through {@link ExtensionInvoker}: an action that
     * throws is logged (rate-limited) and skipped without affecting later
     * actions or the already-fired bullets.</p>
     *
     * @param player      the shooting player
     * @param gunStack    the gun item stack the shot was fired from
     * @param records     the live bullet records registered for this shot
     * @param postActions the actions collected by the predicate registry
     */
    private static void runPostShootActions(ServerPlayer player, ItemStack gunStack,
                                            List<BulletRecord> records, List<PostShootAction> postActions) {
        if (postActions.isEmpty()) {
            return;
        }
        List<BulletHandle> handles = List.copyOf(new ArrayList<BulletHandle>(records));
        ShootingEnginePlan.runActions(postActions, action -> action.execute(player, gunStack, handles));
    }

    // --- Step 5: Attribute snapshot --------------------------------------

    /**
     * Builds the {@link BulletSnapshot} freezing the final values of all ten
     * framework attributes (each resolved through its {@code attribute_meta}
     * entry's {@code binds} target), the gun's inherent traits, the resolved
     * damage type and the shooter identity.
     *
     * @param player         the shooting player (attributes read from here)
     * @param gunStack       the gun item stack (used for trait merge)
     * @param gunData        the gun data (gun id, instance uuid, per-gun state)
     * @param registryAccess the runtime registry view, captured once at the
     *                       {@code fire} entry point and reused here (attribute
     *                       reads, trait merge and damage-type resolution all
     *                       share this view)
     * @param gunDefinition  the gun definition (inherent traits; already resolved in this shot)
     * @param fireRate       the final {@code fire_rate} value already resolved by the
     *                       fire-rate gate (reused; not re-read here)
     * @return a new {@link BulletSnapshot} ready to be embedded in a bullet
     */
    private static BulletSnapshot buildSnapshot(
            ServerPlayer player, ItemStack gunStack, GunData gunData, RegistryAccess registryAccess,
            GunDefinition gunDefinition, double fireRate) {
        Map<ResourceLocation, Double> stats = collectAttributeStats(player, registryAccess, fireRate);
        // Merge gun inherent traits with installed plugin traits.
        // The gun definition was already resolved in {@link #fire}'s scope; pass it through
        // so the merge does not re-query the guns registry.
        Map<ResourceLocation, Boolean> traits = new HashMap<>(
                TraitMergeService.computeTraits(gunStack, registryAccess, gunDefinition));
        Holder<DamageType> damageType = resolveDamageType(player, gunData);
        return new BulletSnapshot(
                stats,
                traits,
                damageType,
                player.getUUID(),
                gunData.gunId(),
                gunData.gunInstanceUuid(),
                Map.of());
    }

    /**
     * Reads the final values of all ten framework attributes from the player,
     * resolving each logical attribute id through its {@code attribute_meta}
     * entry's {@code binds} target before reading the entity's final value
     * (逻辑属性 id → binds 目标原版属性 → 实体最终值).
     *
     * <p><strong>Degradation semantics:</strong> any missing link in the
     * resolution chain — metadata entry absent, {@code binds} target
     * unregistered, or the bound attribute not mounted on the player —
     * degrades to {@code 0.0} without throwing, matching the degradation
     * contract of {@link org.yanbwe.modularshoot.degradation.AttributeBindsDegradationHandler}.</p>
     *
     * <p>The snapshot keys stay the logical attribute ids (never the bound
     * target ids): downstream consumers such as {@code PenetrationHandler},
     * {@code CollisionDetector}, {@code BulletTickHandler} and
     * {@link #applySpread} all read the snapshot by logical id. Uses a
     * {@link LinkedHashMap} so the iteration order is deterministic
     * (insertion order), which makes snapshot debugging and log output
     * stable.</p>
     *
     * @param player         the player to read attributes from
     * @param registryAccess the runtime registry view, resolved once by the
     *                       caller (all ten reads share this view)
     * @param fireRate       the final {@code fire_rate} value already resolved
     *                       by the fire-rate gate; stored into the snapshot
     *                       without re-reading the attribute chain
     * @return a mutable map of logical attribute id → final double value
     */
    private static Map<ResourceLocation, Double> collectAttributeStats(
            ServerPlayer player, RegistryAccess registryAccess, double fireRate) {
        Map<ResourceLocation, Double> stats = new LinkedHashMap<>();
        stats.put(FIRE_RATE_ID, fireRate);
        stats.put(HIT_DAMAGE_ID, AttributeResolver.readFinalValue(player, HIT_DAMAGE_ID, registryAccess));
        stats.put(RANGE_ID, AttributeResolver.readFinalValue(player, RANGE_ID, registryAccess));
        stats.put(ACCURACY_YAW_ID, AttributeResolver.readFinalValue(player, ACCURACY_YAW_ID, registryAccess));
        stats.put(ACCURACY_PITCH_ID, AttributeResolver.readFinalValue(player, ACCURACY_PITCH_ID, registryAccess));
        stats.put(ENTITY_PENETRATION_ID, AttributeResolver.readFinalValue(player, ENTITY_PENETRATION_ID, registryAccess));
        stats.put(BULLET_SPEED_ID, AttributeResolver.readFinalValue(player, BULLET_SPEED_ID, registryAccess));
        stats.put(BULLET_SIZE_ID, AttributeResolver.readFinalValue(player, BULLET_SIZE_ID, registryAccess));
        stats.put(BLOCK_PENETRATION_ID, AttributeResolver.readFinalValue(player, BLOCK_PENETRATION_ID, registryAccess));
        stats.put(PELLET_COUNT_ID, AttributeResolver.readFinalValue(player, PELLET_COUNT_ID, registryAccess));
        return stats;
    }

    /**
     * Resolves the damage type for the bullet.
     *
     * <p>Reads the reserved per-gun state {@code modularshoot:ammo_damage_type}.
     * If the value is non-empty it is parsed as a {@link ResourceLocation} and
     * resolved to a {@link Holder<DamageType>} from the damage-type registry.
     * If the value is empty, not a valid resource location (third-party mod
     * junk written via GunState), or the referenced damage type is not
     * registered, the framework default {@code modularshoot:bullet_damage}
     * is used (降级 + WARN，不抛未检查异常).</p>
     *
     * @param player  the shooting player (provides registry access)
     * @param gunData the gun data (carries the per-gun state)
     * @return the resolved damage type holder; never {@code null}
     */
    private static Holder<DamageType> resolveDamageType(ServerPlayer player, GunData gunData) {
        String damageTypeId = readDamageTypePreset(gunData, player.registryAccess());
        if (damageTypeId.isEmpty()) {
            return ModularShootDamageTypes.holderOrThrow(player.registryAccess());
        }
        Optional<ResourceLocation> parsed = tryParseDamageTypeId(damageTypeId);
        if (parsed.isEmpty()) {
            // 第三方模组经 GunState 写入乱值时降级（与下方 not-found 分支同款
            // "降级 + WARN" 风格，不炸掉服务端射击路径）。
            ModularShoot.LOGGER.warn(
                    "Damage type {} is not a valid resource location; falling back to default.",
                    damageTypeId);
            return ModularShootDamageTypes.holderOrThrow(player.registryAccess());
        }
        ResourceKey<DamageType> key = ResourceKey.create(Registries.DAMAGE_TYPE, parsed.get());
        Optional<Holder.Reference<DamageType>> holder =
                player.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolder(key);
        if (holder.isPresent()) {
            return holder.get();
        }
        ModularShoot.LOGGER.warn(
                "Damage type {} not found in registry; falling back to default.",
                damageTypeId);
        return ModularShootDamageTypes.holderOrThrow(player.registryAccess());
    }

    /**
     * 纯函数 seam(TDD)：经类型化状态访问器读取伤害类型预设。
     *
     * <p>必须走 {@link GunData#getStateValue} 而非原始 tag 的 {@code getString}：
     * backing tag 的每个条目是 {@code {type, value}} 嵌套 compound，原始读取恒为
     * {@code ""}，预设会永远失效。状态 id 未注册（上层模组未自行注册该约定状态）
     * 或值为空时返回 {@code ""}；值存在但类型不是 String（上层模组误注册了其它类型）
     * 时降级为 {@code ""} + WARN，不炸射击路径。</p>
     *
     * @param gunData        the gun data (carries the per-gun state)
     * @param registryAccess the runtime registry view
     * @return the preset damage-type id string, or {@code ""} when absent/invalid
     */
    static String readDamageTypePreset(GunData gunData, RegistryAccess registryAccess) {
        Object raw = gunData.getStateValue(AMMO_DAMAGE_TYPE_STATE_ID, registryAccess);
        if (raw instanceof String s) {
            return s;
        }
        if (raw != null) {
            ModularShoot.LOGGER.warn(
                    "State {} holds a non-string value ({}); ignoring the damage type preset.",
                    AMMO_DAMAGE_TYPE_STATE_ID, raw);
        }
        return "";
    }

    /**
     * 纯函数 seam（TDD）：把 per-gun state 写入的伤害类型 id 解析为
     * {@link ResourceLocation}。非法字符串（第三方模组/损坏 state 写入的乱值）
     * 返回 {@link Optional#empty()} 而非抛出
     * {@code ResourceLocationSyntaxException}，由调用方降级到默认伤害类型
     * （与射击管线其余步骤的"降级 + WARN"哲学一致）。
     *
     * @param damageTypeId the raw state string (e.g.
     *                     {@code "modularshoot:bullet_damage"})
     * @return the parsed location, or empty when the string is not a valid
     *         resource location
     */
    static Optional<ResourceLocation> tryParseDamageTypeId(String damageTypeId) {
        return Optional.ofNullable(ResourceLocation.tryParse(damageTypeId));
    }

    // --- Step 6: Spread --------------------------------------------------

    /**
     * Applies elliptical spread to the player's server-side look angle.
     *
     * <p>The spread is computed entirely on the server to prevent cracked
     * clients from bypassing it. The {@code accuracy_yaw} and
     * {@code accuracy_pitch} values are read from the already-frozen
     * snapshot so that any in-flight trait modification after spawn does not
     * retroactively change this bullet's initial direction.</p>
     *
     * @param player   the shooting player (look angle and random source)
     * @param snapshot the frozen bullet snapshot (carries accuracy stats)
     * @return the deflected direction vector
     */
    private static Vec3 applySpread(ServerPlayer player, BulletSnapshot snapshot) {
        Vec3 lookAngle = player.getLookAngle();
        double accuracyYaw = snapshot.getStat(ACCURACY_YAW_ID);
        double accuracyPitch = snapshot.getStat(ACCURACY_PITCH_ID);
        RandomSource random = player.level().getRandom();
        return SpreadCalculator.applySpread(lookAngle, accuracyYaw, accuracyPitch, random);
    }

    // --- Step 7: Register bullets ----------------------------------------

    /**
     * 注册单发全部弹丸。每颗深拷贝快照、逐弹丸独立变体 roll、
     * 逐颗执行效果贡献者、独立散布采样、独立
     * ID 与视觉组合，并逐颗完成注册与网络标记（CreationCoordinator，
     * 短寿命子弹保证为逐子弹语义）。音效与第三人称动画由调用方在循环外保持一次。
     *
     * @param player        the shooting player
     * @param gunStack      the gun item stack being fired
     * @param snapshot      the frozen per-shot snapshot (shared base; each pellet copies it)
     * @param gunData       the firing gun's data (already resolved in {@link #fire}'s scope)
     * @param gunDefinition the gun definition (declared variants; already resolved in
     *                      {@link #fire}'s scope)
     * @return all registered pellet records, in registration order
     */
    private static List<BulletRecord> registerPellets(
            ServerPlayer player, ItemStack gunStack, BulletSnapshot snapshot, GunData gunData,
            GunDefinition gunDefinition, VariantPoolService.PoolBuild variantPool) {
        int pellets = resolvePelletCount(snapshot);
        // 变体池由调用方在提交冷却前构建（同一 (gunDef, gunData, registry) 每发只
        // 构建一次），逐弹丸仅做独立 roll。
        List<BulletRecord> records = new ArrayList<>(pellets);
        for (int i = 0; i < pellets; i++) {
            BulletSnapshot copy = snapshot.copy();
            // 变体池逐弹丸独立 roll：每颗独立选举，霰弹中可
            // 混合出现不同变体；无选中 → 本颗普通弹（静默）。在 copy 之后、效果贡献者
            // 之前执行 → 变体 damage_type 覆盖 ammo 预设（变体优先），效果贡献者可
            // 叠加在变体结果之上。
            VariantPoolService.rollFromPool(variantPool, player.level().getRandom())
                    .ifPresent(id -> VariantPoolService.apply(id, player.registryAccess(), copy));
            // 效果贡献者按注册顺序改写本颗快照。
            ShootEffectRegistry.applyEffects(player, gunStack, copy, i, pellets);
            Vec3 direction = applySpread(player, copy);        // 每颗独立散布采样（纯函数）
            BulletRecord record = registerBullet(player, copy, direction, gunData);
            if (record == null) {
                // Active-bullet budget exhausted (per-dimension or per-player
                // limit): stop spawning further pellets for this shot.
                break;
            }
            records.add(record);
            // isDebugEnabled 守卫——参数（含 getString）在 DEBUG
            // 关闭时也逐弹丸求值。
            if (ModularShoot.LOGGER.isDebugEnabled()) {
                ModularShoot.LOGGER.debug("Pellet fired: id={}, gun={}, player={}, pellet={}/{}",
                        record.getBulletId(), gunData.gunId(), player.getName().getString(), i + 1, pellets);
            }
        }
        return records;
    }

    /**
     * clamp(round(pellet_count), 1, MAX_PELLETS)；超上限 WARN（防恶意配置性能爆炸）。
     *
     * <p>极端值路径（行为安全，无需显式防御）：{@code Math.round(NaN) = 0} → 落到
     * {@code < 1} 分支，静默退化为单弹丸；{@code Math.round(+inf)} 溢出为
     * {@code Long.MAX_VALUE}，强转 {@code int} 截断为负 → 同样落到 {@code < 1}
     * 分支退化为单弹丸。两种情况都不会产生越界循环或非法值。</p>
     */
    private static int resolvePelletCount(BulletSnapshot snapshot) {
        int pellets = (int) Math.round(snapshot.getStat(PELLET_COUNT_ID));
        if (pellets < 1) {
            return 1;                       // 属性缺失/未挂载时静默退化为单弹丸
        }
        if (pellets > MAX_PELLETS) {
            ModularShoot.LOGGER.warn("Pellet count {} exceeds MAX_PELLETS {}; clamping.", pellets, MAX_PELLETS);
            return MAX_PELLETS;
        }
        return pellets;
    }

    /**
     * Creates and registers a {@link BulletRecord} with the per-dimension
     * {@code BulletManager}.
     *
     * <p>The bullet spawns at the player's eye position to avoid the body
     * collision box blocking the first tick. Creation, id allocation, visual
     * composition and registration are delegated to
     * {@link CreationCoordinator}, which also performs the short-life network
     * marking — so {@code BulletManager} stays storage-only.</p>
     *
     * <p>The player-firing path supplies the in-scope {@code gunData} directly
     * (already resolved in {@link #fire}'s scope), so no reverse inventory
     * lookup is needed.</p>
     *
     * @param player     the shooting player (eye position and level)
     * @param snapshot   the frozen bullet snapshot
     * @param direction  the initial flight direction (post-spread)
     * @param gunData    the firing gun's data (already resolved in
     *                   {@link #fire}'s scope); never {@code null} on this path
     * @return the live, registered {@link BulletRecord} with
     *         creation-frozen composed style, or {@code null} when the active
     *         bullet budget rejected it
     */
    private static @Nullable BulletRecord registerBullet(
            ServerPlayer player, BulletSnapshot snapshot, Vec3 direction,
            GunData gunData) {
        Vec3 position = player.getEyePosition();
        return CreationCoordinator.INSTANCE.fireBullet(
                player.level(), position, direction, snapshot, player.getUUID(), gunData);
    }

    // --- Step 8: Sound ---------------------------------------------------

    /**
     * Plays the gun's {@code shoot} sound at the shooter's position.
     *
     * <p>The sound id is read from {@link GunDefinition#sounds()} under the
     * {@code "shoot"} slot. If the slot is absent or the sound event is not
     * registered, no sound is played. The first argument to
     * {@code playSound} is {@code null} so that every nearby player hears
     * the shot (the shooter is not excluded).</p>
     *
     * <p>The sound is played <b>bound to the shooting player</b>
     * ({@code Level.playSound(Player, Entity, ...)} sends the
     * {@code ClientboundSoundEntityPacket}, which the client renders as an
     * entity-following sound instance). The audible source therefore tracks
     * the shooter's position every tick: a fast-moving player keeps hearing
     * their own shot instead of outrunning a fixed-coordinate sound.</p>
     *
     * <p>When the gun definition declares a {@code sound_range} (audible
     * radius in blocks), the event is wrapped with
     * {@link SoundEvent#createFixedRangeEvent(ResourceLocation, float)} so
     * datapack authors can tune how far the shot is heard; absent → the
     * sound event's own range (default 16) applies. The broadcast radius is
     * evaluated at fire time from the shooter's position, unchanged.</p>
     *
     * @param player         the shooting player (position and level)
     * @param gunDefinition  the gun definition (carries the sound bindings)
     */
    private static void playShootSound(ServerPlayer player, GunDefinition gunDefinition) {
        ResourceLocation soundId = GunSounds.get(gunDefinition, SHOOT_SOUND_SLOT).orElse(null);
        if (soundId == null) {
            return;
        }
        SoundEvent soundEvent = BuiltInRegistries.SOUND_EVENT.get(soundId);
        if (soundEvent == null) {
            ModularShoot.LOGGER.warn(
                    "Shoot sound {} not found in SOUND_EVENT registry; skipping playback.",
                    soundId);
            return;
        }
        // sound_range 存在时用固定可闻半径事件播放（Level.playSound 无 range 参数）。
        SoundEvent effective = GunSounds.getRange(gunDefinition)
                .map(range -> SoundEvent.createFixedRangeEvent(soundId, range))
                .orElse(soundEvent);
        player.level().playSound(
                null,
                player,
                effective,
                SoundSource.PLAYERS,
                SHOOT_VOLUME,
                SHOOT_PITCH);
    }

    // --- Step 9: PostShootEvent ------------------------------------------

    /**
     * Fires the non-cancelable {@link PostShootEvent} on the NeoForge event
     * bus.
     *
     * <p>This event carries the live, already-registered
     * {@link BulletRecord}s of every pellet so that listeners observe the
     * bullets in their initial in-flight state. The event is never canceled;
     * to suppress a shot a listener must use {@link PreShootEvent}
     * instead.</p>
     *
     * @param player   the shooting player
     * @param gunStack the gun item stack the shot was fired from
     * @param records  every live bullet record registered for this shot, in
     *                 registration order
     */
    private static void firePostShootEvent(
            ServerPlayer player, ItemStack gunStack, List<BulletRecord> records) {
        PostShootEvent event = new PostShootEvent(player, gunStack, records);
        NeoForge.EVENT_BUS.post(event);
    }
}
