package org.yanbwe.modularshoot.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.support.TestCollisionLevel;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

/**
 * {@link DamageApplier} 纯逻辑测试：通过记录型实体捕获 {@code hurt()} 入参，
 * 覆盖无敌帧清零、负伤害归零、快照伤害类型透传、运行期射手归属（在线/离线/
 * 快照射手过期）以及直接实体始终为空。盔甲/附魔减伤由原版 {@code LivingEntity}
 * 处理，不在本类重复验证。
 */
class DamageApplierTest {

    private TestRegistryAccess access;
    private TestCollisionLevel level;
    private Holder<DamageType> arrowType;

    @BeforeEach
    void setUp() {
        access = TestRegistryAccess.create();
        level = new TestCollisionLevel(access);
        arrowType = access.registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DamageTypes.ARROW);
    }

    private static final class RecordingEntity extends Entity {
        private DamageSource capturedSource;
        private float capturedAmount = Float.NaN;
        private int invulnerableTimeAtHurt = -1;
        private int hurtCalls;

        RecordingEntity(Level level) {
            super(EntityType.ARMOR_STAND, level);
        }

        @Override
        protected void defineSynchedData(SynchedEntityData.Builder builder) {
        }

        @Override
        protected void readAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        protected void addAdditionalSaveData(CompoundTag tag) {
        }

        @Override
        public boolean hurt(DamageSource source, float amount) {
            hurtCalls++;
            capturedSource = source;
            capturedAmount = amount;
            invulnerableTimeAtHurt = invulnerableTime;
            return true;
        }
    }

    private BulletRecord bullet(Holder<DamageType> type, UUID runtimeShooter, UUID snapshotShooter) {
        BulletSnapshot snapshot = new BulletSnapshot(
                new HashMap<>(), new HashMap<>(), type, snapshotShooter, null, null, new HashMap<>());
        return new BulletRecord(snapshot, runtimeShooter, Vec3.ZERO, new Vec3(1, 0, 0), 1, ComposedBulletStyle.DEFAULT);
    }

    @Test
    void clearsInvulnerabilityFramesAndForwardsDamageAndType() {
        RecordingEntity target = new RecordingEntity(level);
        target.invulnerableTime = 17;
        DamageApplier.applyDamage(bullet(arrowType, null, null), target, 3.5);
        assertEquals(1, target.hurtCalls);
        assertEquals(0, target.invulnerableTimeAtHurt, "i-frames are cleared before hurt()");
        assertEquals(0, target.invulnerableTime, "the field stays cleared because the recording hurt does not reset it");
        assertEquals(3.5f, target.capturedAmount);
        assertSame(arrowType, target.capturedSource.typeHolder(), "snapshot damage type is used verbatim");
    }

    @Test
    void negativeDamageIsClampedToZero() {
        RecordingEntity target = new RecordingEntity(level);
        DamageApplier.applyDamage(bullet(arrowType, null, null), target, -12.75);
        assertEquals(1, target.hurtCalls);
        assertEquals(0.0f, target.capturedAmount, "negative post-processor output never heals");
    }

    @Test
    void zeroDamageIsStillDelivered() {
        RecordingEntity target = new RecordingEntity(level);
        DamageApplier.applyDamage(bullet(arrowType, null, null), target, 0.0);
        assertEquals(1, target.hurtCalls);
        assertEquals(0.0f, target.capturedAmount);
    }

    @Test
    void offlineOrNullShooterProducesAttackerlessSource() {
        RecordingEntity target = new RecordingEntity(level);
        DamageApplier.applyDamage(bullet(arrowType, UUID.randomUUID(), null), target, 1.0);
        assertNull(target.capturedSource.getEntity(), "offline shooter degrades to no attacker");
        assertNull(target.capturedSource.getDirectEntity());

        DamageApplier.applyDamage(bullet(arrowType, null, UUID.randomUUID()), target, 1.0);
        assertNull(target.capturedSource.getEntity(), "stale snapshot shooter is not used for attribution");
        assertNull(target.capturedSource.getDirectEntity());
    }

    @Test
    void onlineShooterBecomesCausingEntityAndDirectEntityStaysNull() {
        UUID shooterId = UUID.randomUUID();
        Player shooter = TestPlayer.create(access, shooterId, "shooter");
        level.setPlayers(List.of(shooter));
        RecordingEntity target = new RecordingEntity(level);
        UUID staleSnapshotShooter = UUID.randomUUID();
        DamageApplier.applyDamage(bullet(arrowType, shooterId, staleSnapshotShooter), target, 2.0);
        assertSame(shooter, target.capturedSource.getEntity(), "runtime shooter uuid resolves the attacker");
        assertNull(target.capturedSource.getDirectEntity(), "bullets are not vanilla direct entities");
        assertEquals(2.0f, target.capturedAmount);
    }
}
