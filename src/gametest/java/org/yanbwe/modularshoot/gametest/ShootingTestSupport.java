package org.yanbwe.modularshoot.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.RegistryAccess;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.bullet.BulletManager;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.network.BulletHitBatchS2CPacket;
import org.yanbwe.modularshoot.network.BulletHitS2CPacket;
import org.yanbwe.modularshoot.network.BulletS2CPacket;
import org.yanbwe.modularshoot.network.GunSyncS2CPacket;
import org.yanbwe.modularshoot.network.PlayerStateS2CPacket;
import org.yanbwe.modularshoot.network.ShootAnimS2CPacket;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.ShootTextureMode;
import org.yanbwe.modularshoot.registry.gun.TextureScaleMode;

/**
 * Shared fixtures for the WP-03 server-side integration GameTests: gun
 * definitions with zero spread and a fast, long-range bullet, plus small
 * accessors for the registered bullet records and gun data.
 */
final class ShootingTestSupport {

    private ShootingTestSupport() {
    }

    static GunDefinition definition(double fireRate, double hitDamage, double range, double bulletSpeed) {
        Map<ResourceLocation, Double> stats = new LinkedHashMap<>();
        stats.put(ModularShootAttributes.FIRE_RATE.getKey().location(), fireRate);
        stats.put(ModularShootAttributes.HIT_DAMAGE.getKey().location(), hitDamage);
        stats.put(ModularShootAttributes.RANGE.getKey().location(), range);
        stats.put(ModularShootAttributes.BULLET_SPEED.getKey().location(), bulletSpeed);
        stats.put(ModularShootAttributes.ACCURACY_YAW.getKey().location(), 0.0);
        stats.put(ModularShootAttributes.ACCURACY_PITCH.getKey().location(), 0.0);
        stats.put(ModularShootAttributes.PELLET_COUNT.getKey().location(), 1.0);
        stats.put(ModularShootAttributes.ENTITY_PENETRATION.getKey().location(), 0.0);
        stats.put(ModularShootAttributes.BLOCK_PENETRATION.getKey().location(), 0.0);
        stats.put(ModularShootAttributes.BULLET_SIZE.getKey().location(), 0.25);
        return new GunDefinition(
                Optional.empty(),
                ResourceLocation.fromNamespaceAndPath("modularshoot", "textures/gun/gametest.png"),
                Optional.empty(),
                ShootTextureMode.PER_SHOT,
                TextureScaleMode.AUTO,
                Map.copyOf(stats),
                Map.of(),
                Map.of(),
                Map.of(),
                Optional.empty(),
                Map.of(),
                Map.of(),
                Optional.empty());
    }


    /**
     * Joins a ticked mock server player the same way
     * {@link net.minecraft.gametest.framework.GameTestHelper#makeMockServerPlayerInLevel()}
     * does, but first declares the clientbound ModularShoot payloads as ad-hoc
     * channels on the mock connection. A real client negotiates them during the
     * configuration phase; the embedded mock connection never does, so without
     * this the login sync would be rejected by the payload channel check.
     */
    @SuppressWarnings("removal")
    static ServerPlayer joinTickedPlayer(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                new GameProfile(UUID.randomUUID(), "wp03-mock-player"), false);
        ServerPlayer player = new ServerPlayer(server, level, cookie.gameProfile(), cookie.clientInformation()) {
            @Override
            public boolean isSpectator() {
                return false;
            }

            @Override
            public boolean isCreative() {
                return true;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        var channels = ChannelAttributes.getOrCreateAdHocChannels(connection);
        channels.add(BulletS2CPacket.TYPE.id());
        channels.add(BulletHitS2CPacket.TYPE.id());
        channels.add(BulletHitBatchS2CPacket.TYPE.id());
        channels.add(GunSyncS2CPacket.TYPE.id());
        channels.add(ShootAnimS2CPacket.TYPE.id());
        channels.add(PlayerStateS2CPacket.TYPE.id());
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        // The mock connection has no netty event loop, so ServerGamePacketListenerImpl.tick()
        // (which drives ServerPlayer.doTick() -> LivingEntity.tick()) never runs on its own.
        // Drive the same per-tick entry point from the GameTest helper so equipment changes,
        // item attribute modifiers and PlayerTickEvent behave like for a real online player.
        helper.onEachTick(() -> {
            if (!player.isRemoved()) {
                player.doTick();
            }
        });
        return player;
    }

    /** Runs {@code body}, releasing {@code cleanup} before rethrowing a failed assertion. */
    static void guarded(Runnable cleanup, Runnable body) {
        try {
            body.run();
        } catch (RuntimeException | Error e) {
            cleanup.run();
            throw e;
        }
    }

    static GunData gunData(ItemStack stack) {
        return stack.get(ModularShootDataComponents.GUN_DATA.get());
    }

    /** Returns the only bullet owned by the given player in this manager, or {@code null}. */
    static BulletRecord soleBulletOwnedBy(BulletManager manager, UUID owner) {
        BulletRecord found = null;
        for (BulletRecord record : manager.getActiveBullets()) {
            if (owner.equals(record.getShooter())) {
                if (found != null) {
                    throw new IllegalStateException("expected exactly one bullet owned by " + owner);
                }
                found = record;
            }
        }
        return found;
    }
}
