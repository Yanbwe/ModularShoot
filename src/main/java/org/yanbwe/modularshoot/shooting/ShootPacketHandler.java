package org.yanbwe.modularshoot.shooting;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.GunModifierFreshness;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.network.GunSyncService;
import org.yanbwe.modularshoot.network.ShootAnimSyncService;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.util.GunRecognition;

/**
 * Server-side orchestrator for
 * {@link org.yanbwe.modularshoot.network.ShootC2SPacket ShootC2SPacket}
 * handling.
 *
 * <p><b>Pipeline:</b> decode → gather request facts →
 * {@link ShootRequestValidator#validate} → hand off to
 * {@link ShootingEngine#fire}. The handler itself never commits a cooldown and
 * never marks the player as firing: the visual {@code isFiring} state is only
 * set after every validation passed, and the fire-rate cooldown is only
 * committed by the engine after the whole shot plan (attributes, traits,
 * variant pool, predicates) was built.</p>
 *
 * <p>Rejections are logged through {@link RateLimitedLogger} keyed by
 * {@code (player, reason)}: the first rejection of a reason in a 60-second
 * window is a WARN, later ones are counted and reported in the next window.
 * A client that keeps sending invalid packets therefore cannot flood the log.
 * Modifier-version mismatches additionally feed
 * {@link ModifierVersionAntiCheat}, which logs the cheat verdict with its own
 * rate-limited key.</p>
 *
 * <p>The class is not instantiable; all methods are static.</p>
 */
public final class ShootPacketHandler {

    private ShootPacketHandler() {
    }

    /**
     * Entry point for a {@code ShootC2SPacket}: gathers the request facts,
     * validates them without side effects and delegates accepted requests to
     * the shooting engine.
     *
     * @param player                the shooting player; must not be {@code null}
     * @param packetModifierVersion the {@code modifierVersion} from the packet
     */
    public static void handleShootRequest(ServerPlayer player, int packetModifierVersion) {
        Objects.requireNonNull(player, "player");
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ItemStack mainHand = player.getMainHandItem();
        RegistryAccess registryAccess = player.registryAccess();
        boolean mainHandIsGun = GunRecognition.isGun(mainHand, registryAccess);
        GunData gunData = mainHandIsGun ? readGunData(mainHand) : null;
        if (mainHandIsGun && gunData == null) {
            // 竞态兜底：绑定枪械的 gun_data 由服务端 tick 通道在拿起 1 tick 内
            // 附加，但客户端可能在附加完成前就
            // 发出首枪——先尝试立即附加再重读一次。
            GunRegistry.ensureGunData(mainHand, registryAccess);
            gunData = readGunData(mainHand);
        }
        // First-shot freshness: a gun kept in a chest, a shulker box, an item
        // entity or an offline player's inventory still carries the modifiers of
        // the generation it was last touched at. Refresh it here — before any
        // gameplay attribute (the fire rate) is read — and re-apply the refreshed
        // item modifiers to the shooter immediately, so this very shot uses the
        // new definition's values instead of the stale ones.
        int acceptedPacketVersion = packetModifierVersion;
        if (mainHandIsGun && gunData != null && !GunModifierFreshness.isFresh(gunData)) {
            int staleModifierVersion = gunData.modifierVersion();
            ItemStack beforeRefresh = mainHand.copy();
            if (GunModifierFreshness.ensureGunModifiersFresh(mainHand, registryAccess)) {
                GunModifierFreshness.reapplyEquipmentModifiers(player, EquipmentSlot.MAINHAND, beforeRefresh, mainHand);
                GunData refreshed = readGunData(mainHand);
                if (refreshed != null) {
                    gunData = refreshed;
                    if (packetModifierVersion == staleModifierVersion) {
                        // The client could only know the pre-refresh version: the refresh
                        // happened while this packet was in flight. Only this exact
                        // just-refreshed transition is accepted; any other mismatch is
                        // still an anti-cheat rejection.
                        acceptedPacketVersion = refreshed.modifierVersion();
                    }
                    GunSyncService.syncToPlayer(player);
                }
            }
        }
        double fireRate = mainHandIsGun ? readFireRate(player) : 0.0;
        UUID playerId = player.getUUID();
        int currentTick = server.getTickCount();
        ShootRequestValidator.Request request = new ShootRequestValidator.Request(
                player.hasContainerOpen(),
                mainHandIsGun,
                gunData != null,
                acceptedPacketVersion,
                gunData != null ? gunData.modifierVersion() : 0,
                fireRate,
                currentTick,
                gunData != null ? FireRateController.lastShootTick(playerId, gunData.gunId()) : null,
                player.isAlive(),
                player.isSpectator());
        ShootRequestValidator.Verdict verdict = ShootRequestValidator.validate(request);
        if (verdict.rejected()) {
            onRejected(player, verdict.reason(), packetModifierVersion, gunData, fireRate, verdict.intervalTicks());
            return;
        }
        ModifierVersionAntiCheat.recordMatch(playerId);
        // 视觉开火状态只在全部校验通过后置位：被拒绝的包不置 isFiring。
        ShootAnimSyncService.getInstance().onShootPacketReceived(player);
        ShootingEngine.fire(player, gunData, fireRate);
    }

    /**
     * Logs one rejected request through the rate-limited logger and updates
     * the modifier-version anti-cheat streak for version mismatches.
     */
    private static void onRejected(ServerPlayer player, ShootRequestValidator.RejectReason reason,
                                   int packetVersion, @Nullable GunData gunData, double fireRate,
                                   int intervalTicks) {
        String playerName = player.getName().getString();
        String key = "shoot_reject:" + player.getUUID() + ":" + reason.name();
        switch (reason) {
            case CONTAINER_OPEN -> RateLimitedLogger.warn(key,
                    "Shoot rejected: player has a container open (player=" + playerName + ")");
            case NOT_HOLDING_GUN -> RateLimitedLogger.warn(key,
                    "Shoot rejected: main hand is not a gun (player=" + playerName + ")");
            case MISSING_GUN_DATA -> RateLimitedLogger.warn(key,
                    "Shoot rejected: gun has no gun_data component (player=" + playerName + ")");
            case MODIFIER_VERSION_MISMATCH -> {
                int serverVersion = gunData != null ? gunData.modifierVersion() : 0;
                ModifierVersionAntiCheat.recordMismatch(player.getUUID(), playerName, packetVersion, serverVersion);
                RateLimitedLogger.warn(key,
                        "Shoot rejected: modifier version mismatch (player=" + playerName
                                + ", packet=" + packetVersion + ", server=" + serverVersion + ")");
            }
            case INVALID_FIRE_RATE -> RateLimitedLogger.warn(key,
                    "Shoot rejected: invalid fire rate (player=" + playerName
                            + ", gun=" + (gunData != null ? gunData.gunId() : null)
                            + ", fireRate=" + fireRate + ")");
            case COOLDOWN -> RateLimitedLogger.warn(key,
                    "Shoot rejected by fire-rate controller (player=" + playerName
                            + ", gun=" + (gunData != null ? gunData.gunId() : null)
                            + ", fireRate=" + fireRate + ", intervalTicks=" + intervalTicks + ")");
            case PLAYER_NOT_ALIVE -> RateLimitedLogger.warn(key,
                    "Shoot rejected: player is not alive (player=" + playerName + ")");
            case SPECTATOR -> RateLimitedLogger.warn(key,
                    "Shoot rejected: player is a spectator (player=" + playerName + ")");
        }
    }

    /**
     * Reads the {@link GunData} component from a gun stack.
     *
     * @param gun the gun item stack
     * @return the {@link GunData}, or {@code null} when the stack carries no
     *         gun-data component
     */
    private static @Nullable GunData readGunData(ItemStack gun) {
        return gun.get(ModularShootDataComponents.GUN_DATA.get());
    }

    /**
     * Resolves the player's final {@code fire_rate} value once, following the
     * {@code attribute_meta} {@code binds} chain (see
     * {@link AttributeResolver#readFinalValue}). A missing link degrades to
     * {@code 0.0}, which the validator treats as an invalid fire rate.
     *
     * @param player the shooting player
     * @return the final {@code fire_rate} attribute value (shots per second)
     */
    private static double readFireRate(ServerPlayer player) {
        return AttributeResolver.readFinalValue(
                player, ModularShootAttributes.FIRE_RATE.getKey().location(), player.registryAccess());
    }
}
