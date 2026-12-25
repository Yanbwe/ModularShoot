package org.yanbwe.modularshoot.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.ChannelAttributes;
import org.yanbwe.modularshoot.attribute.AttributeResolver;
import org.yanbwe.modularshoot.attribute.ModularShootAttributes;
import org.yanbwe.modularshoot.bullet.BulletManager;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.GunModifierFreshness;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.network.BulletHitBatchS2CPacket;
import org.yanbwe.modularshoot.network.BulletHitS2CPacket;
import org.yanbwe.modularshoot.network.BulletS2CPacket;
import org.yanbwe.modularshoot.network.GunSyncS2CPacket;
import org.yanbwe.modularshoot.network.PlayerStateS2CPacket;
import org.yanbwe.modularshoot.network.ShootAnimSyncService;
import org.yanbwe.modularshoot.network.ShootAnimS2CPacket;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.shooting.FireRateController;
import org.yanbwe.modularshoot.shooting.ShootPacketHandler;
import org.yanbwe.modularshoot.trait.RemoveReason;

/**
 * WP-03 server-side integration GameTests driving the real packet handler,
 * shooting engine, fire-rate controller, bullet manager and server tick loop
 * with a real (mock) server player placed in the level.
 *
 * <p>F4: an accepted shot registers a bullet that hits a spawned pig exactly
 * once with the definition damage; an exhausted per-player budget rejects the
 * shot without consuming the cooldown; a bullet past the configured maximum
 * lifetime is removed by the next server tick; a validation-rejected request
 * leaves the firing animation state and the cooldown untouched.</p>
 *
 * <p>F7: guns generated at definition generation vN are stored in a chest, a
 * shulker box, an item entity and an offline player inventory, then the
 * definition is replaced through a real provider refresh (vN+1). The first
 * use of each gun after the refresh (equipment change event, or the login
 * inventory scan) must stamp the new generation and the very first shot must
 * use the new fire rate, damage and interval.</p>
 */
@GameTestHolder("modularshoot")
@PrefixGameTestTemplate(false)
public class ShootingIntegrationGameTests {

    private static final ResourceLocation FIRE_RATE_ID = ModularShootAttributes.FIRE_RATE.getKey().location();
    private static final ResourceLocation HIT_DAMAGE_ID = ModularShootAttributes.HIT_DAMAGE.getKey().location();
    private static final ResourceLocation BULLET_SPEED_ID = ModularShootAttributes.BULLET_SPEED.getKey().location();

    private static ResourceLocation gunId(String path) {
        return ResourceLocation.fromNamespaceAndPath("modularshoot", path);
    }

    private static ItemStack freshGun(ResourceLocation gunId, RegistryAccess access) {
        ItemStack gun = GunRegistry.createGunStack(gunId, access);
        GunModifierFreshness.ensureGunModifiersFresh(gun, access);
        return gun;
    }

    private static void place(ServerPlayer player, Vec3 feet) {
        player.setPos(feet.x, feet.y, feet.z);
        player.setYRot(0.0F);
        player.setXRot(0.0F);
        player.setNoGravity(true);
    }

    /** Releases every piece of global state a mock player can leave behind. */
    private static Runnable playerCleanup(MinecraftServer server, ServerPlayer player, RegistrationHandle handle) {
        AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            UUID id = player.getUUID();
            BulletManager.evictBulletsOwnedByEverywhere(id);
            FireRateController.clearPlayer(id);
            ShootAnimSyncService.getInstance().dropPlayerForReset(id);
            server.getPlayerList().remove(player);
            handle.unregister();
        };
    }

    /** A ticked mock player plus the payloads its mock connection was asked to send to the client. */
    private record CapturedPlayer(ServerPlayer player, List<CustomPacketPayload> outbound, EmbeddedChannel channel) {
    }

    /** Records every custom payload written toward the mock client connection while forwarding it unchanged. */
    private static final class OutboundPayloadCapture extends ChannelOutboundHandlerAdapter {
        private final List<CustomPacketPayload> outbound;

        private OutboundPayloadCapture(List<CustomPacketPayload> outbound) {
            this.outbound = outbound;
        }

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) throws Exception {
            if (message instanceof ClientboundCustomPayloadPacket packet) {
                outbound.add(packet.payload());
            } else if (message instanceof CustomPacketPayload payload) {
                outbound.add(payload);
            }
            super.write(context, message, promise);
        }
    }

    /**
     * Joins a ticked mock server player like {@link ShootingTestSupport#joinTickedPlayer}, but keeps the
     * embedded connection so this test can observe the server-to-client payloads produced by the real hit
     * broadcast path. No client packet handler runs here: this proves only what the server sends.
     */
    @SuppressWarnings("removal")
    private static CapturedPlayer joinTickedPlayerCapturingOutbound(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(
                new GameProfile(UUID.randomUUID(), "wp07-feedback-mock-player"), false);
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
        EmbeddedChannel channel = new EmbeddedChannel(connection);
        List<CustomPacketPayload> outbound = new ArrayList<>();
        channel.pipeline().addLast("wp07_outbound_payload_capture", new OutboundPayloadCapture(outbound));
        var channels = ChannelAttributes.getOrCreateAdHocChannels(connection);
        channels.add(BulletS2CPacket.TYPE.id());
        channels.add(BulletHitS2CPacket.TYPE.id());
        channels.add(BulletHitBatchS2CPacket.TYPE.id());
        channels.add(GunSyncS2CPacket.TYPE.id());
        channels.add(ShootAnimS2CPacket.TYPE.id());
        channels.add(PlayerStateS2CPacket.TYPE.id());
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        helper.onEachTick(() -> {
            if (!player.isRemoved()) {
                player.doTick();
            }
        });
        return new CapturedPlayer(player, outbound, channel);
    }

    /** Builds on the shared zero-spread fixture, adding a penetration value and hit-feedback sound bindings. */
    private static GunDefinition feedbackDefinition(double fireRate, double hitDamage, double range, double bulletSpeed,
                                                    double entityPenetration, Map<String, ResourceLocation> sounds) {
        GunDefinition base = ShootingTestSupport.definition(fireRate, hitDamage, range, bulletSpeed);
        Map<ResourceLocation, Double> stats = new LinkedHashMap<>(base.stats());
        stats.put(ModularShootAttributes.ENTITY_PENETRATION.getKey().location(), entityPenetration);
        return new GunDefinition(base.name(), base.texture(), base.shootTexture(), base.shootTextureMode(),
                base.textureScale(), Map.copyOf(stats), base.traits(), base.slots(), Map.copyOf(sounds),
                base.bulletStyle(), base.variants(), base.extraValues(), base.soundRange(), base.attributeMount());
    }

    /** Flattens every hit carried by all captured hit batches for one bullet, preserving send order. */
    private static List<BulletHitS2CPacket> feedbackHits(List<CustomPacketPayload> outbound, int bulletId) {
        List<BulletHitS2CPacket> hits = new ArrayList<>();
        for (CustomPacketPayload payload : outbound) {
            if (payload instanceof BulletHitBatchS2CPacket batch) {
                for (BulletHitS2CPacket hit : batch.hits()) {
                    if (hit.bulletId() == bulletId) {
                        hits.add(hit);
                    }
                }
            }
        }
        return hits;
    }

    /** Compact payload-type counts for assertion diagnostics. */
    private static String payloadSummary(List<CustomPacketPayload> outbound) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (CustomPacketPayload payload : outbound) {
            counts.merge(payload.type().id().toString(), 1, Integer::sum);
        }
        return counts.toString();
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp03_real_shot")
    @SuppressWarnings("removal")
    public void realShotThroughHandlerHitsTargetOnceWithDefinitionDamage(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp03_real_shot");
        RegistrationHandle handle = GunRegistry.registerGun(gunId,
                ShootingTestSupport.definition(4.0, 6.0, 100.0, 60.0));
        try {
            final ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
            final UUID owner = player.getUUID();
            final Vec3 feet = helper.absoluteVec(new Vec3(0.5, 20.0, 0.5));
            place(player, feet);
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            final Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new Vec3(0.5, 21.3, 3.5));
            pig.setNoGravity(true);
            final BulletManager manager = BulletManager.get(level);
            final Runnable cleanup = playerCleanup(server, player, handle);
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                int tick = server.getTickCount();
                GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                helper.assertTrue(data != null, "main hand gun must carry gun data");
                double fireRateAttr = AttributeResolver.readFinalValue(player, FIRE_RATE_ID, access);
                helper.assertTrue(fireRateAttr == 4.0, "equipped gun must mount fire_rate 4.0, got " + fireRateAttr);
                ShootPacketHandler.handleShootRequest(player, data.modifierVersion());
                BulletRecord bullet = ShootingTestSupport.soleBulletOwnedBy(manager, owner);
                helper.assertTrue(bullet != null, "an accepted shot must register exactly one bullet");
                helper.assertTrue(bullet.getSnapshot().getStat(FIRE_RATE_ID) == 4.0,
                        "bullet snapshot fire_rate must be the definition value 4.0, got "
                                + bullet.getSnapshot().getStat(FIRE_RATE_ID));
                helper.assertTrue(bullet.getSnapshot().getStat(HIT_DAMAGE_ID) == 6.0,
                        "bullet snapshot hit_damage must be the definition value 6.0, got "
                                + bullet.getSnapshot().getStat(HIT_DAMAGE_ID));
                Integer last = FireRateController.lastShootTick(owner, gunId);
                helper.assertTrue(last != null && last == tick,
                        "accepted shot must commit the cooldown at tick " + tick + ", got " + last);
                helper.assertTrue(ShootAnimSyncService.getInstance().isFiring(owner),
                        "accepted shot must set the firing animation state");
                helper.assertTrue(pig.getHealth() == 10.0F, "pig starts at full health, got " + pig.getHealth());
                helper.runAfterDelay(20, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    helper.assertTrue(pig.getHealth() == 4.0F,
                            "one bullet with hit_damage 6.0 must leave the pig at 4.0, got " + pig.getHealth());
                    helper.assertTrue(pig.isAlive(), "the pig must survive a single hit");
                    helper.assertTrue(manager.getActiveBulletCount(owner) == 0,
                            "the bullet must be removed on its first hit");
                    helper.assertTrue(last.equals(FireRateController.lastShootTick(owner, gunId)),
                            "no second shot may be committed after the first hit");
                    helper.runAfterDelay(10, () -> ShootingTestSupport.guarded(cleanup, () -> {
                        helper.assertTrue(pig.getHealth() == 4.0F,
                                "damage must be applied exactly once, got " + pig.getHealth());
                        helper.assertTrue(manager.getActiveBulletCount(owner) == 0,
                                "no bullet remains after the hit");
                        pig.discard();
                        cleanup.run();
                        helper.succeed();
                    }));
                }));
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp03_budget")
    @SuppressWarnings("removal")
    public void exhaustedBulletBudgetRejectsShotWithoutConsumingCooldown(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp03_budget");
        RegistrationHandle handle = GunRegistry.registerGun(gunId,
                ShootingTestSupport.definition(4.0, 6.0, 100.0, 60.0));
        try {
            final ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
            final UUID owner = player.getUUID();
            final Vec3 feet = helper.absoluteVec(new Vec3(0.5, 20.0, 0.5));
            place(player, feet);
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            final BulletManager manager = BulletManager.get(level);
            final Runnable cleanup = playerCleanup(server, player, handle);
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                int limit = ModularShootCommonConfig.getBulletLimitPerPlayer();
                Vec3 far = new Vec3(30000.0, 100.0, 30000.0);
                List<Integer> dummies = new ArrayList<>();
                try {
                    for (int i = 0; i < limit; i++) {
                        int id = manager.nextBulletId();
                        BulletRecord dummy = new BulletRecord(
                                new BulletSnapshot(Map.of(), Map.of(), null, null, null, null, Map.of()),
                                owner, far, new Vec3(1.0, 0.0, 0.0), id, ComposedBulletStyle.DEFAULT);
                        helper.assertTrue(manager.addBullet(dummy), "dummy bullet " + i + " must be accepted");
                        dummies.add(id);
                    }
                    helper.assertTrue(manager.getActiveBulletCount(owner) == limit,
                            "budget must be exactly full before the shot, got " + manager.getActiveBulletCount(owner));
                    GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                    ShootPacketHandler.handleShootRequest(player, data.modifierVersion());
                    helper.assertTrue(manager.getActiveBulletCount(owner) == limit,
                            "a budget-rejected shot must not register a bullet");
                    helper.assertTrue(FireRateController.lastShootTick(owner, gunId) == null,
                            "a budget-rejected shot must not consume the cooldown");
                    helper.runAfterDelay(5, () -> ShootingTestSupport.guarded(cleanup, () -> {
                        helper.assertTrue(FireRateController.lastShootTick(owner, gunId) == null,
                                "the cooldown must stay untouched after a budget-rejected shot");
                        helper.assertTrue(manager.getActiveBulletCount(owner) <= limit,
                                "no extra bullet may appear after the rejected shot");
                        cleanup.run();
                        helper.succeed();
                    }));
                } finally {
                    for (int id : dummies) {
                        manager.removeBullet(id, RemoveReason.MANUAL);
                    }
                }
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp03_reject")
    @SuppressWarnings("removal")
    public void rejectedShotRequestLeavesFiringStateAndCooldownUntouched(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp03_reject");
        RegistrationHandle handle = GunRegistry.registerGun(gunId,
                ShootingTestSupport.definition(4.0, 6.0, 100.0, 60.0));
        try {
            final ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
            final UUID owner = player.getUUID();
            place(player, helper.absoluteVec(new Vec3(0.5, 20.0, 0.5)));
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            final BulletManager manager = BulletManager.get(level);
            final Runnable cleanup = playerCleanup(server, player, handle);
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                helper.assertTrue(AttributeResolver.readFinalValue(player, FIRE_RATE_ID, access) == 4.0,
                        "gun must be equipped with fire_rate 4.0 before the rejected request");
                ShootPacketHandler.handleShootRequest(player, data.modifierVersion() + 7);
                helper.assertTrue(manager.getActiveBulletCount(owner) == 0,
                        "a modifier-version mismatch must not register a bullet");
                helper.assertTrue(FireRateController.lastShootTick(owner, gunId) == null,
                        "a rejected request must not consume the cooldown");
                helper.assertTrue(!ShootAnimSyncService.getInstance().isFiring(owner),
                        "a rejected request must not set the firing animation state");
                cleanup.run();
                helper.succeed();
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp03_lifetime")
    @SuppressWarnings("removal")
    public void bulletPastMaxLifetimeIsRemovedByTheNextServerTick(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp03_lifetime");
        RegistrationHandle handle = GunRegistry.registerGun(gunId,
                ShootingTestSupport.definition(4.0, 1.0, 1000.0, 20.0));
        try {
            final ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
            final UUID owner = player.getUUID();
            place(player, helper.absoluteVec(new Vec3(0.5, 20.0, 0.5)));
            player.setXRot(-90.0F);
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            final BulletManager manager = BulletManager.get(level);
            final Runnable cleanup = playerCleanup(server, player, handle);
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                ShootPacketHandler.handleShootRequest(player, data.modifierVersion());
                BulletRecord bullet = ShootingTestSupport.soleBulletOwnedBy(manager, owner);
                helper.assertTrue(bullet != null, "the shot must register one bullet");
                final int bulletId = bullet.getBulletId();
                int maxLifetime = ModularShootCommonConfig.getBulletMaxLifetimeTicks();
                for (int i = 0; i < maxLifetime; i++) {
                    bullet.incrementAge();
                }
                helper.assertTrue(manager.getBulletById(bulletId) != null,
                        "a bullet at exactly the maximum age is still active before the tick");
                helper.runAfterDelay(1, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    helper.assertTrue(manager.getBulletById(bulletId) == null,
                            "the next server tick must remove a bullet older than the maximum lifetime");
                    helper.assertTrue(bullet.getAge() == maxLifetime + 1,
                            "the lifetime branch increments age before removing, got " + bullet.getAge());
                    cleanup.run();
                    helper.succeed();
                }));
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 400, batch = "wp03_reload")
    @SuppressWarnings("removal")
    public void staleGunsInContainersDropsAndOfflineInventoryUseNewDefinitionOnFirstUse(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp03_reload");
        GunDefinition v1 = ShootingTestSupport.definition(4.0, 5.0, 100.0, 30.0);
        GunDefinition v2 = ShootingTestSupport.definition(10.0, 9.0, 120.0, 40.0);
        AtomicReference<GunDefinition> current = new AtomicReference<>(v1);
        RegistrationHandle handle = GunRegistry.registerGunDefinitionProvider(() -> Map.of(gunId, current.get()));
        final Runnable[] cleanupRef = new Runnable[1];
        try {
            final ServerPlayer player = ShootingTestSupport.joinTickedPlayer(helper);
            final UUID owner = player.getUUID();
            final FakePlayer offline = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "wp03_offline"));
            final UUID offlineId = offline.getUUID();
            final Vec3 feet = helper.absoluteVec(new Vec3(0.5, 20.0, 0.5));
            place(player, feet);
            final Vec3 dropPos = helper.absoluteVec(new Vec3(0.5, 21.0, 0.5));
            final BulletManager manager = BulletManager.get(level);
            final AtomicBoolean closed = new AtomicBoolean();
            final Runnable cleanup = () -> {
                if (!closed.compareAndSet(false, true)) {
                    return;
                }
                for (UUID id : List.of(owner, offlineId)) {
                    BulletManager.evictBulletsOwnedByEverywhere(id);
                    FireRateController.clearPlayer(id);
                    ShootAnimSyncService.getInstance().dropPlayerForReset(id);
                }
                server.getPlayerList().remove(player);
                handle.unregister();
            };
            cleanupRef[0] = cleanup;
            long genV1 = DefinitionGeneration.current();
            ItemStack chestGun = freshGun(gunId, access);
            ItemStack boxGun = freshGun(gunId, access);
            ItemStack dropGun = freshGun(gunId, access);
            ItemStack offlineGun = freshGun(gunId, access);
            List<ItemStack> guns = List.of(chestGun, boxGun, dropGun, offlineGun);
            int[] baseVersions = new int[guns.size()];
            long[] baseRevisions = new long[guns.size()];
            for (int i = 0; i < guns.size(); i++) {
                GunData base = ShootingTestSupport.gunData(guns.get(i));
                helper.assertTrue(base.definitionGeneration() == genV1,
                        "gun " + i + " must be generated at vN generation " + genV1 + ", got " + base.definitionGeneration());
                baseVersions[i] = base.modifierVersion();
                baseRevisions[i] = base.revision();
            }
            BlockPos chestPos = new BlockPos(3, 20, 3);
            helper.setBlock(chestPos, Blocks.CHEST);
            final ChestBlockEntity chest = helper.getBlockEntity(chestPos);
            chest.setItem(0, chestGun);
            ItemStack shulker = new ItemStack(Items.SHULKER_BOX);
            shulker.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(boxGun)));
            chest.setItem(1, shulker);
            final ItemEntity drop = new ItemEntity(level, dropPos.x, dropPos.y, dropPos.z, dropGun);
            drop.setNoGravity(true);
            drop.setPickUpDelay(32767);
            level.addFreshEntity(drop);
            offline.getInventory().items.set(0, offlineGun);
            offline.getInventory().selected = 0;
            // vN+1: a real provider refresh advances the definition generation.
            current.set(v2);
            handle.refresh();
            final long genV2 = DefinitionGeneration.current();
            helper.assertTrue(genV2 > genV1, "provider refresh must advance the definition generation");
            // Scenario 1: take the gun out of a chest and equip it.
            ItemStack taken = chest.removeItem(0, 1);
            assertStale(helper, taken, genV1, baseVersions[0], baseRevisions[0], "chest");
            player.setItemSlot(EquipmentSlot.MAINHAND, taken);
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                assertFresh(helper, player.getMainHandItem(), genV2, baseVersions[0], baseRevisions[0], "chest equipment change");
                assertFirstShot(helper, server, manager, player, owner, gunId, genV2, 10.0, 9.0, 40.0, "chest");
                clearShotState(owner, gunId);
                // Scenario 2: take the gun out of a shulker box and equip it.
                ItemStack box = chest.removeItem(1, 1);
                ItemContainerContents contents = box.get(DataComponents.CONTAINER);
                helper.assertTrue(contents != null, "the shulker box must keep its container contents");
                ItemStack boxGunOut = contents.getStackInSlot(0).copy();
                assertStale(helper, boxGunOut, genV1, baseVersions[1], baseRevisions[1], "shulker box");
                player.setItemSlot(EquipmentSlot.MAINHAND, boxGunOut);
                helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    assertFresh(helper, player.getMainHandItem(), genV2, baseVersions[1], baseRevisions[1], "shulker box equipment change");
                    assertFirstShot(helper, server, manager, player, owner, gunId, genV2, 10.0, 9.0, 40.0, "shulker box");
                    clearShotState(owner, gunId);
                    // Scenario 3: pick the gun up from an item entity (real pickup path).
                    ItemStack dropped = drop.getItem();
                    assertStale(helper, dropped, genV1, baseVersions[2], baseRevisions[2], "item entity");
                    drop.setPickUpDelay(0);
                    helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                        helper.assertTrue(drop.isRemoved(), "the item entity must have been picked up");
                        ItemStack picked = null;
                        int pickedSlot = -1;
                        for (int i = 1; i < player.getInventory().items.size(); i++) {
                            if (ShootingTestSupport.gunData(player.getInventory().items.get(i)) != null) {
                                picked = player.getInventory().items.get(i);
                                pickedSlot = i;
                                break;
                            }
                        }
                        helper.assertTrue(picked != null, "the picked-up gun must be in the player inventory");
                        assertFresh(helper, picked, genV2, baseVersions[2], baseRevisions[2], "item entity pickup");
                        player.getInventory().selected = pickedSlot;
                        helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                            assertFresh(helper, player.getMainHandItem(), genV2, baseVersions[2], baseRevisions[2], "item entity equipment change");
                            assertFirstShot(helper, server, manager, player, owner, gunId, genV2, 10.0, 9.0, 40.0, "item entity");
                            clearShotState(owner, gunId);
                        // Scenario 4: an offline inventory is refreshed by the real login scan.
                        NeoForge.EVENT_BUS.post(new PlayerEvent.PlayerLoggedInEvent(offline));
                        ItemStack offlineHeld = offline.getMainHandItem();
                        assertFresh(helper, offlineHeld, genV2, baseVersions[3], baseRevisions[3], "offline inventory login");
                        GunModifierFreshness.reapplyEquipmentModifiers(offline, EquipmentSlot.MAINHAND, ItemStack.EMPTY, offlineHeld);
                        double offlineRate = AttributeResolver.readFinalValue(offline, FIRE_RATE_ID, access);
                        helper.assertTrue(offlineRate == 10.0,
                                "offline player fire_rate after login refresh must be 10.0, got " + offlineRate);
                        assertFirstShot(helper, server, manager, offline, offlineId, gunId, genV2, 10.0, 9.0, 40.0, "offline inventory");
                        clearShotState(offlineId, gunId);
                        cleanup.run();
                        helper.succeed();
                    }));
                        }));
                }));
            }));
        } catch (RuntimeException | Error e) {
            if (cleanupRef[0] != null) {
                cleanupRef[0].run();
            } else {
                handle.unregister();
            }
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp07_hit_feedback_ordinary")
    @SuppressWarnings("removal")
    public void ordinaryHitEmitsServerFeedbackBatchForNearbyShooter(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp07_feedback_ordinary");
        ResourceLocation hurtSound = ResourceLocation.fromNamespaceAndPath("minecraft", "entity.generic.hurt");
        RegistrationHandle handle = GunRegistry.registerGun(gunId, feedbackDefinition(4.0, 6.0, 100.0, 60.0, 0.0,
                Map.of("hit_entity", hurtSound)));
        try {
            CapturedPlayer captured = joinTickedPlayerCapturingOutbound(helper);
            ServerPlayer player = captured.player();
            UUID owner = player.getUUID();
            place(player, helper.absoluteVec(new Vec3(0.5, 20.0, 0.5)));
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            Pig pig = helper.spawnWithNoFreeWill(EntityType.PIG, new Vec3(0.5, 21.3, 3.5));
            pig.setNoGravity(true);
            BulletManager manager = BulletManager.get(level);
            Runnable playerCleanup = playerCleanup(server, player, handle);
            Runnable cleanup = () -> {
                pig.discard();
                playerCleanup.run();
            };
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                helper.assertTrue(data != null, "main hand gun must carry gun data");
                ShootPacketHandler.handleShootRequest(player, data.modifierVersion());
                BulletRecord bullet = ShootingTestSupport.soleBulletOwnedBy(manager, owner);
                helper.assertTrue(bullet != null, "an accepted shot must register exactly one bullet");
                int bulletId = bullet.getBulletId();
                helper.runAfterDelay(20, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    captured.channel().runPendingTasks();
                    List<BulletHitS2CPacket> hits = feedbackHits(captured.outbound(), bulletId);
                    helper.assertTrue(pig.getHealth() == 4.0F,
                            "one bullet with hit_damage 6.0 must leave the pig at 4.0, got " + pig.getHealth());
                    helper.assertTrue(pig.isAlive(), "the pig must survive a single hit");
                    helper.assertTrue(manager.getActiveBulletCount(owner) == 0,
                            "the bullet must be removed on its first hit");
                    helper.assertTrue(hits.size() == 1,
                            "exactly one hit feedback for bullet " + bulletId + " was expected, got " + hits.size()
                                    + " (" + hits + "); captured payload types " + payloadSummary(captured.outbound()));
                    BulletHitS2CPacket hit = hits.get(0);
                    helper.assertTrue(hit.hitType() == BulletHitS2CPacket.HitType.ENTITY,
                            "an ordinary entity hit must be reported as ENTITY, got " + hit.hitType());
                    helper.assertTrue(hit.hitEntityId() == pig.getId(),
                            "the hit feedback must identify the hit pig " + pig.getId() + ", got " + hit.hitEntityId());
                    helper.assertTrue(hurtSound.equals(hit.soundId()),
                            "the hit feedback must carry the configured hit_entity sound " + hurtSound + ", got " + hit.soundId());
                    helper.assertTrue(!hit.kill(), "a non-lethal ordinary hit must report kill=false");
                    cleanup.run();
                    helper.succeed();
                }));
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    @GameTest(template = "empty", timeoutTicks = 200, batch = "wp07_hit_feedback_penetration")
    @SuppressWarnings("removal")
    public void penetratingHitEmitsPierceThenTerminalFeedbackBatches(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        RegistryAccess access = level.registryAccess();
        ResourceLocation gunId = gunId("gametest_wp07_feedback_penetration");
        ResourceLocation hurtSound = ResourceLocation.fromNamespaceAndPath("minecraft", "entity.generic.hurt");
        ResourceLocation pierceSound = ResourceLocation.fromNamespaceAndPath("minecraft", "block.anvil.land");
        RegistrationHandle handle = GunRegistry.registerGun(gunId, feedbackDefinition(4.0, 6.0, 100.0, 30.0, 1.0,
                Map.of("hit_entity", hurtSound, "hit_pierce", pierceSound)));
        try {
            CapturedPlayer captured = joinTickedPlayerCapturingOutbound(helper);
            ServerPlayer player = captured.player();
            UUID owner = player.getUUID();
            place(player, helper.absoluteVec(new Vec3(0.5, 20.0, 0.5)));
            player.setItemSlot(EquipmentSlot.MAINHAND, freshGun(gunId, access));
            Pig first = helper.spawnWithNoFreeWill(EntityType.PIG, new Vec3(0.5, 21.3, 3.5));
            Pig second = helper.spawnWithNoFreeWill(EntityType.PIG, new Vec3(0.5, 21.3, 6.5));
            first.setNoGravity(true);
            second.setNoGravity(true);
            BulletManager manager = BulletManager.get(level);
            Runnable playerCleanup = playerCleanup(server, player, handle);
            Runnable cleanup = () -> {
                first.discard();
                second.discard();
                playerCleanup.run();
            };
            helper.runAfterDelay(2, () -> ShootingTestSupport.guarded(cleanup, () -> {
                GunData data = ShootingTestSupport.gunData(player.getMainHandItem());
                helper.assertTrue(data != null, "main hand gun must carry gun data");
                ShootPacketHandler.handleShootRequest(player, data.modifierVersion());
                BulletRecord bullet = ShootingTestSupport.soleBulletOwnedBy(manager, owner);
                helper.assertTrue(bullet != null, "an accepted shot must register exactly one bullet");
                int bulletId = bullet.getBulletId();
                helper.runAfterDelay(20, () -> ShootingTestSupport.guarded(cleanup, () -> {
                    captured.channel().runPendingTasks();
                    List<BulletHitS2CPacket> hits = feedbackHits(captured.outbound(), bulletId);
                    helper.assertTrue(first.getHealth() == 4.0F,
                            "the pierced first pig must take the bullet's 6.0 damage and stay at 4.0, got " + first.getHealth());
                    helper.assertTrue(second.getHealth() == 4.0F,
                            "the terminal second pig must take the bullet's 6.0 damage and stay at 4.0, got " + second.getHealth());
                    helper.assertTrue(first.isAlive() && second.isAlive(), "both pigs must survive the 6.0 damage hit");
                    helper.assertTrue(manager.getActiveBulletCount(owner) == 0,
                            "one penetration charge lets the bullet pass the first pig and be removed by the second");
                    helper.assertTrue(hits.size() == 2,
                            "two hits for bullet " + bulletId + " were expected (PIERCE then ENTITY), got " + hits.size()
                                    + " (" + hits + "); captured payload types " + payloadSummary(captured.outbound()));
                    BulletHitS2CPacket pierce = hits.get(0);
                    helper.assertTrue(pierce.hitType() == BulletHitS2CPacket.HitType.PIERCE,
                            "the first pig hit must be reported as PIERCE, got " + pierce.hitType());
                    helper.assertTrue(pierce.hitEntityId() == first.getId(),
                            "the PIERCE feedback must identify the first pig " + first.getId() + ", got " + pierce.hitEntityId());
                    helper.assertTrue(pierceSound.equals(pierce.soundId()),
                            "the PIERCE feedback must carry the configured hit_pierce sound " + pierceSound + ", got " + pierce.soundId());
                    helper.assertTrue(!pierce.kill(), "a non-lethal PIERCE hit must report kill=false");
                    BulletHitS2CPacket terminal = hits.get(1);
                    helper.assertTrue(terminal.hitType() == BulletHitS2CPacket.HitType.ENTITY,
                            "the second pig hit, where penetration is exhausted, must be reported as ENTITY, got " + terminal.hitType());
                    helper.assertTrue(terminal.hitEntityId() == second.getId(),
                            "the terminal ENTITY feedback must identify the second pig " + second.getId() + ", got " + terminal.hitEntityId());
                    helper.assertTrue(hurtSound.equals(terminal.soundId()),
                            "the terminal ENTITY feedback must carry the configured hit_entity sound " + hurtSound + ", got " + terminal.soundId());
                    helper.assertTrue(!terminal.kill(), "a non-lethal terminal hit must report kill=false");
                    cleanup.run();
                    helper.succeed();
                }));
            }));
        } catch (RuntimeException | Error e) {
            handle.unregister();
            throw e;
        }
    }

    private static void assertStale(GameTestHelper helper, ItemStack stack, long genV1, int baseVersion,
                                    long baseRevision, String carrier) {
        GunData data = ShootingTestSupport.gunData(stack);
        helper.assertTrue(data != null, carrier + " gun must carry gun data");
        helper.assertTrue(data.definitionGeneration() == genV1,
                carrier + " gun must still be stamped with the old generation, got " + data.definitionGeneration());
        helper.assertTrue(data.modifierVersion() == baseVersion,
                carrier + " gun must still carry the old modifier version, got " + data.modifierVersion());
        helper.assertTrue(data.revision() == baseRevision,
                carrier + " gun must still carry the old revision, got " + data.revision());
    }

    private static void assertFresh(GameTestHelper helper, ItemStack stack, long genV2, int baseVersion,
                                    long baseRevision, String path) {
        GunData data = ShootingTestSupport.gunData(stack);
        helper.assertTrue(data != null, path + ": gun must carry gun data");
        helper.assertTrue(data.definitionGeneration() == genV2,
                path + ": generation must be refreshed to " + genV2 + ", got " + data.definitionGeneration());
        helper.assertTrue(data.modifierVersion() == baseVersion + 1,
                path + ": modifier version must be bumped once, expected " + (baseVersion + 1) + ", got " + data.modifierVersion());
        helper.assertTrue(data.revision() != baseRevision, path + ": revision must change on refresh");
    }

    private static void clearShotState(UUID owner, ResourceLocation gunId) {
        BulletManager.evictBulletsOwnedByEverywhere(owner);
        FireRateController.clearPlayer(owner);
        ShootAnimSyncService.getInstance().dropPlayerForReset(owner);
    }

    private static void assertFirstShot(GameTestHelper helper, MinecraftServer server, BulletManager manager,
                                        ServerPlayer shooter, UUID owner, ResourceLocation gunId, long genV2,
                                        double expectedRate, double expectedDamage, double expectedSpeed,
                                        String carrier) {
        RegistryAccess access = shooter.registryAccess();
        double fireRateAttr = AttributeResolver.readFinalValue(shooter, FIRE_RATE_ID, access);
        helper.assertTrue(fireRateAttr == expectedRate,
                carrier + ": player fire_rate attribute must be " + expectedRate + ", got " + fireRateAttr);
        double damageAttr = AttributeResolver.readFinalValue(shooter, HIT_DAMAGE_ID, access);
        helper.assertTrue(damageAttr == expectedDamage,
                carrier + ": player hit_damage attribute must be " + expectedDamage + ", got " + damageAttr);
        GunData data = ShootingTestSupport.gunData(shooter.getMainHandItem());
        helper.assertTrue(data.definitionGeneration() == genV2, carrier + ": shot gun must be at the new generation");
        int tick = server.getTickCount();
        ShootPacketHandler.handleShootRequest(shooter, data.modifierVersion());
        BulletRecord bullet = ShootingTestSupport.soleBulletOwnedBy(manager, owner);
        helper.assertTrue(bullet != null, carrier + ": the first shot after the refresh must register a bullet");
        helper.assertTrue(bullet.getSnapshot().getStat(FIRE_RATE_ID) == expectedRate,
                carrier + ": first-shot snapshot fire_rate must be " + expectedRate + ", got "
                        + bullet.getSnapshot().getStat(FIRE_RATE_ID));
        helper.assertTrue(bullet.getSnapshot().getStat(HIT_DAMAGE_ID) == expectedDamage,
                carrier + ": first-shot snapshot hit_damage must be " + expectedDamage + ", got "
                        + bullet.getSnapshot().getStat(HIT_DAMAGE_ID));
        helper.assertTrue(bullet.getSnapshot().getStat(BULLET_SPEED_ID) == expectedSpeed,
                carrier + ": first-shot snapshot bullet_speed must be " + expectedSpeed + ", got "
                        + bullet.getSnapshot().getStat(BULLET_SPEED_ID));
        Integer last = FireRateController.lastShootTick(owner, gunId);
        helper.assertTrue(last != null && last == tick,
                carrier + ": first shot must commit the cooldown at tick " + tick + ", got " + last);
        helper.assertTrue(FireRateController.isReady(tick + 2, last, expectedRate),
                carrier + ": the new fire rate 10/s must allow the next shot two ticks later");
        helper.assertTrue(!FireRateController.isReady(tick + 1, last, expectedRate),
                carrier + ": the new fire rate 10/s must still be cooling down one tick later");
        helper.assertTrue(ShootAnimSyncService.getInstance().isFiring(owner),
                carrier + ": the accepted first shot must set the firing state");
    }
}
