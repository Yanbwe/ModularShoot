package org.yanbwe.modularshoot.bullet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.trait.TraitHookRegistryTestSupport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WP-03 / R9 benchmark: the per-tick cost of the bullet visibility query for
 * 10 players and 4096 active bullets, comparing the current 64-block grid
 * index ({@link BulletManager#getActiveBulletsInRange}) with a faithful
 * in-test replica of the previous per-chunk (16-block) bucket index and with a
 * plain full scan.
 *
 * <p>This test prints its measurements to stdout (captured in the JUnit XML
 * report) and only asserts that the new index returns exactly the same ids as
 * the replica. The numbers are machine-dependent; record them in
 * {@code docs/实施记录-WP03.md} together with the hardware line printed
 * here.</p>
 */
class SpatialIndexBenchmarkTest {

    static {
        net.neoforged.fml.loading.LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        net.minecraft.SharedConstants.setVersion(net.minecraft.DetectedVersion.BUILT_IN);
        net.minecraft.server.Bootstrap.bootStrap();
        net.neoforged.neoforge.registries.GameData.unfreezeData();
    }

    private static final ResourceKey<Level> DIM_KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse("test:benchmark_dim"));
    private static final int BULLETS = 4096;
    private static final int PLAYERS = 10;
    private static final int ROUNDS = 5;
    private static final int WARMUP_TICKS = 150;
    private static final int MEASURED_TICKS = 200;

    /**
     * Faithful replica of the previous implementation (git HEAD): per-chunk
     * buckets keyed by {@code ChunkPos.asLong}, a scan window of
     * {@code floor(radius / 16) + 2} chunks in each direction, a
     * {@code LinkedHashSet} result and no ordering guarantee.
     */
    private static final class ChunkIndexReplica {
        private static final int CHUNK = 16;
        private final Map<Long, Set<BulletRecord>> buckets = new HashMap<>();

        void add(BulletRecord bullet) {
            Vec3 p = bullet.getPosition();
            long key = net.minecraft.world.level.ChunkPos.asLong(
                    net.minecraft.core.SectionPos.blockToSectionCoord(p.x),
                    net.minecraft.core.SectionPos.blockToSectionCoord(p.z));
            buckets.computeIfAbsent(key, k -> java.util.concurrent.ConcurrentHashMap.newKeySet()).add(bullet);
        }

        java.util.Collection<BulletRecord> query(Vec3 center, double radius) {
            int centerChunkX = net.minecraft.core.SectionPos.blockToSectionCoord(center.x);
            int centerChunkZ = net.minecraft.core.SectionPos.blockToSectionCoord(center.z);
            int chunkRadius = (int) Math.floor(radius / 16.0) + 2;
            Set<BulletRecord> result = new java.util.LinkedHashSet<>();
            for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
                for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                    Set<BulletRecord> bucket = buckets.get(
                            net.minecraft.world.level.ChunkPos.asLong(centerChunkX + dx, centerChunkZ + dz));
                    if (bucket == null) {
                        continue;
                    }
                    for (BulletRecord bullet : bucket) {
                        Vec3 p = bullet.getPosition();
                        double ddx = Math.abs(center.x - p.x);
                        double ddz = Math.abs(center.z - p.z);
                        if (Math.max(ddx, ddz) <= radius) {
                            result.add(bullet);
                        }
                    }
                }
            }
            return result;
        }
    }

    private static BulletRecord bullet(int id, Vec3 pos) {
        return new BulletRecord(
                new BulletSnapshot(new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>()),
                null, pos, new Vec3(1, 0, 0), id, ComposedBulletStyle.DEFAULT);
    }

    private static Set<Integer> ids(List<BulletRecord> records) {
        Set<Integer> ids = new HashSet<>();
        for (BulletRecord record : records) {
            ids.add(record.getBulletId());
        }
        return ids;
    }

    private static Set<Integer> fullScan(List<BulletRecord> all, Vec3 center, double radius) {
        Set<Integer> ids = new HashSet<>();
        for (BulletRecord bullet : all) {
            Vec3 p = bullet.getPosition();
            if (Math.max(Math.abs(p.x - center.x), Math.abs(p.z - center.z)) <= radius) {
                ids.add(bullet.getBulletId());
            }
        }
        return ids;
    }

    private record Scenario(String name, double radius, boolean clustered) {
    }

    @Test
    void benchmarkSpatialQueriesForTenPlayersAnd4096Bullets() {
        TraitHookRegistryTestSupport.clear();
        System.out.println("BENCH-T10-HARDWARE os=" + System.getProperty("os.name") + " " + System.getProperty("os.version")
                + " arch=" + System.getProperty("os.arch") + " cpus=" + Runtime.getRuntime().availableProcessors()
                + " java=" + System.getProperty("java.version"));
        System.out.println("BENCH-T10-CONFIG bullets=" + BULLETS + " players=" + PLAYERS
                + " warmupTicks=" + WARMUP_TICKS + " measuredTicks=" + MEASURED_TICKS);

        // Players spread over the same 1024x1024 area as the bullets.
        Random random = new Random(0x5EEDL);
        Vec3[] spreadPlayers = new Vec3[PLAYERS];
        for (int i = 0; i < PLAYERS; i++) {
            spreadPlayers[i] = new Vec3(random.nextDouble() * 1024 - 512, 64, random.nextDouble() * 1024 - 512);
        }

        for (Scenario scenario : List.of(
                new Scenario("uniform-r64", 64, false),
                new Scenario("uniform-r160", 160, false),
                new Scenario("uniform-r256", 256, false),
                new Scenario("uniform-r512", 512, false),
                new Scenario("clustered-r160", 160, true))) {
            runScenario(scenario, spreadPlayers, random);
        }
    }

    private static void runScenario(Scenario scenario, Vec3[] spreadPlayers, Random random) {
        TraitHookRegistryTestSupport.clear();
        BulletManager manager = new BulletManager(DIM_KEY);
        ChunkIndexReplica replica = new ChunkIndexReplica();
        List<BulletRecord> all = new ArrayList<>(BULLETS);
        Vec3[] players = new Vec3[PLAYERS];
        System.arraycopy(spreadPlayers, 0, players, 0, PLAYERS);

        int id = 0;
        if (scenario.clustered()) {
            // Every player is in an active fight: ~410 bullets within 96 blocks of them.
            int perPlayer = BULLETS / PLAYERS;
            int remainder = BULLETS % PLAYERS;
            for (int p = 0; p < PLAYERS; p++) {
                int count = perPlayer + (p < remainder ? 1 : 0);
                for (int k = 0; k < count; k++) {
                    Vec3 pos = new Vec3(players[p].x + random.nextDouble() * 192 - 96, 64,
                            players[p].z + random.nextDouble() * 192 - 96);
                    BulletRecord record = bullet(id++, pos);
                    assertTrue(manager.addBullet(record));
                    replica.add(record);
                    all.add(record);
                }
            }
        } else {
            for (; id < BULLETS; id++) {
                Vec3 pos = new Vec3(random.nextDouble() * 1024 - 512, 64, random.nextDouble() * 1024 - 512);
                BulletRecord record = bullet(id, pos);
                assertTrue(manager.addBullet(record));
                replica.add(record);
                all.add(record);
            }
        }
        assertEquals(BULLETS, manager.getActiveBulletCount());

        // Correctness: the new index and the faithful replica must return identical id sets.
        for (Vec3 player : players) {
            Set<Integer> expected = ids(new ArrayList<>(replica.query(player, scenario.radius())));
            Set<Integer> actual = ids(manager.getActiveBulletsInRange(player, scenario.radius()));
            assertEquals(expected, actual, "id sets differ for " + scenario.name() + " at " + player);
        }
        long candidatesOld = 0;
        long candidatesGrid = 0;
        for (Vec3 player : players) {
            candidatesOld += replica.query(player, scenario.radius()).size();
            candidatesGrid += manager.getActiveBulletsInRange(player, scenario.radius()).size();
        }

        // Each approach is timed in its own block (no cache/JIT cross-pollution),
        // three rounds of warmup + measured ticks; the median is reported.
        double[] oldRounds = new double[ROUNDS];
        double[] gridRounds = new double[ROUNDS];
        double[] fullRounds = new double[ROUNDS];
        long sink = 0;
        for (int round = 0; round < ROUNDS; round++) {
            for (int tick = 0; tick < WARMUP_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += replica.query(player, scenario.radius()).size();
                }
            }
            long t0 = System.nanoTime();
            for (int tick = 0; tick < MEASURED_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += replica.query(player, scenario.radius()).size();
                }
            }
            oldRounds[round] = (System.nanoTime() - t0) / 1000.0 / MEASURED_TICKS;

            for (int tick = 0; tick < WARMUP_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += manager.getActiveBulletsInRange(player, scenario.radius()).size();
                }
            }
            long t1 = System.nanoTime();
            for (int tick = 0; tick < MEASURED_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += manager.getActiveBulletsInRange(player, scenario.radius()).size();
                }
            }
            gridRounds[round] = (System.nanoTime() - t1) / 1000.0 / MEASURED_TICKS;

            for (int tick = 0; tick < WARMUP_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += fullScan(all, player, scenario.radius()).size();
                }
            }
            long t2 = System.nanoTime();
            for (int tick = 0; tick < MEASURED_TICKS; tick++) {
                for (Vec3 player : players) {
                    sink += fullScan(all, player, scenario.radius()).size();
                }
            }
            fullRounds[round] = (System.nanoTime() - t2) / 1000.0 / MEASURED_TICKS;
        }
        assertTrue(sink > 0);
        double replicaUsPerTick = median(oldRounds);
        double gridUsPerTick = median(gridRounds);
        double fullUsPerTick = median(fullRounds);
        System.out.printf(java.util.Locale.ROOT,
                "BENCH-T10 scenario=%s radius=%.0f bullets=%d players=%d hitsPerPlayer=%d oldChunkUsPerTick=%.1f [%.1f..%.1f] grid64UsPerTick=%.1f [%.1f..%.1f] fullScanUsPerTick=%.1f [%.1f..%.1f] oldNsPerQuery=%.0f gridNsPerQuery=%.0f oldOverGrid=%.2fx gridOverFullScan=%.2fx%n",
                scenario.name(), scenario.radius(), BULLETS, PLAYERS, candidatesOld / PLAYERS,
                replicaUsPerTick, min(oldRounds), max(oldRounds),
                gridUsPerTick, min(gridRounds), max(gridRounds),
                fullUsPerTick, min(fullRounds), max(fullRounds),
                replicaUsPerTick * 1000.0 / PLAYERS, gridUsPerTick * 1000.0 / PLAYERS,
                replicaUsPerTick / gridUsPerTick, fullUsPerTick / gridUsPerTick);
    }

    private static double min(double[] values) {
        double m = Double.MAX_VALUE;
        for (double v : values) m = Math.min(m, v);
        return m;
    }

    private static double max(double[] values) {
        double m = 0;
        for (double v : values) m = Math.max(m, v);
        return m;
    }

    private static double median(double[] values) {
        double[] copy = values.clone();
        java.util.Arrays.sort(copy);
        return copy[copy.length / 2];
    }
}
