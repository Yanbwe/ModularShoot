package org.yanbwe.modularshoot.support;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * 可编程的 {@link Level} 测试桩：碰撞测试注入方块射线结果与实体候选列表，
 * 并记录查询次数与每次射线的起点，用于验证最近命中、去重与缓存复用。
 */
public final class TestCollisionLevel extends TestPlayer.StubLevel {

    private final Deque<BlockHitResult> clipResults = new ArrayDeque<>();
    private final List<ClipContext> clipContexts = new ArrayList<>();
    private List<LivingEntity> candidates = List.of();
    private List<Player> players = List.of();
    private int entityQueries;

    public TestCollisionLevel(RegistryAccess access) {
        super(access);
    }

    /** 依次返回给定的方块射线结果；队列耗尽后返回 MISS。 */
    public void enqueueClipResults(BlockHitResult... results) {
        for (BlockHitResult result : results) {
            clipResults.addLast(result);
        }
    }

    /** 设置实体候选查询固定返回的列表。 */
    public void setCandidates(List<LivingEntity> candidates) {
        this.candidates = List.copyOf(candidates);
    }

    /** 设置按 UUID 可解析的在线玩家。 */
    public void setPlayers(List<Player> players) {
        this.players = List.copyOf(players);
    }

    public int clipCalls() {
        return clipContexts.size();
    }

    public List<ClipContext> clipContexts() {
        return List.copyOf(clipContexts);
    }

    public int entityQueryCalls() {
        return entityQueries;
    }

    public static BlockHitResult blockHit(double x, double y, double z, BlockPos pos, Direction face) {
        return new BlockHitResult(new Vec3(x, y, z), face, pos, false);
    }

    @Override
    public BlockHitResult clip(ClipContext context) {
        clipContexts.add(context);
        BlockHitResult next = clipResults.pollFirst();
        return next != null ? next : BlockHitResult.miss(context.getTo(), Direction.UP, BlockPos.ZERO);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends Entity> List<T> getEntitiesOfClass(Class<T> clazz, AABB area) {
        entityQueries++;
        List<T> found = new ArrayList<>();
        for (LivingEntity candidate : candidates) {
            if (clazz.isInstance(candidate) && area.intersects(candidate.getBoundingBox())) {
                found.add((T) candidate);
            }
        }
        return found;
    }

    @Override
    public List<? extends Player> players() {
        return players;
    }

    @Override
    public Player getPlayerByUUID(UUID uniqueId) {
        for (Player player : players) {
            if (player.getUUID().equals(uniqueId)) {
                return player;
            }
        }
        return null;
    }
}
