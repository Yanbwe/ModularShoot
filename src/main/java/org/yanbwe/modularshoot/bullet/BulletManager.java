package org.yanbwe.modularshoot.bullet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Objects;
import java.util.UUID;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.client.render.BulletRenderManager;
import org.yanbwe.modularshoot.trait.RemoveReason;

/**
 * Per-dimension manager for all active bullets.
 *
 * <p>Bullets are lightweight data records ({@link BulletRecord}) rather than
 * Minecraft entities, so the framework can sustain thousands of in-flight
 * bullets without entity creation/destruction overhead. Each dimension
 * ({@link Level}) owns exactly one {@code BulletManager} instance, obtained via
 * {@link #get(Level)}. Bullets never cross dimensions: a bullet registered to a
 * dimension lives its entire lifetime there.</p>
 *
 * <h2>Per-dimension instance storage</h2>
 * <p>Instances are kept in a {@link WeakHashMap} keyed by {@link Level} so that
 * when a dimension unloads and the {@code Level} becomes unreachable the
 * corresponding manager is automatically garbage-collected. The map is wrapped
 * with {@link Collections#synchronizedMap} and the get-or-create path in
 * {@link #get(Level)} synchronizes externally to make the compound operation
 * atomic.</p>
 *
 * <p><b>Important:</b> this class deliberately does <em>not</em> hold a strong
 * reference to the {@link Level}. Storing the {@code Level} would create a
 * value→key strong reference that defeats the {@code WeakHashMap}'s weak key,
 * preventing dimension unload cleanup. Only the lightweight
 * {@link ResourceKey Level dimension key} is retained for logging.</p>
 *
 * <h2>Spatial querying</h2>
 * <p>Collision detection does not iterate every world entity. The
 * {@code BulletTickHandler} maintains a per-tick, per-chunk entity
 * candidate cache (query box + candidate list) and every bullet in a chunk
 * shares one {@code Level.getEntitiesOfClass} query whose box contains its
 * step search box.</p>
 *
 * <p>The manager additionally keeps a per-chunk
 * spatial index ({@code long chunk-key → Set<BulletRecord>}, see
 * {@link ChunkPos#asLong(int, int)}) so the network sync path
 * ({@link org.yanbwe.modularshoot.network.BulletSyncService}) can query
 * only the bullets near a player instead of scanning every active bullet each
 * tick (eliminating the {@code O(子弹数 × 玩家数)} scan). The index is kept
 * consistent as bullets move across chunk boundaries via a position listener
 * attached to each registered {@link BulletRecord} (see
 * {@link BulletRecord#setPosition}) and as bullets are removed (see
 * {@link #removeBullet}).
 *
 * <p><b>Layer note:</b> {@code BulletManager} (common) currently
 * imports {@link org.yanbwe.modularshoot.client.render.BulletRenderManager}
 * (client) to resolve the client-side render manager in
 * {@link #getClientLevel(Level)}. This is a known layering limitation of the
 * current implementation.</p>
 *
 * <p><b>Concurrency:</b> every index mutation ({@link #addBullet},
 * {@link #removeBullet}, cross-chunk re-bucketing via the position listener)
 * happens on the server's main thread. The {@code ConcurrentHashMap} bucket
 * map plus concurrent inner sets are therefore primarily there so the
 * per-tick <em>read-only</em> sync pass is weakly consistent while the single
 * main-thread tick mutates the index — concurrent <em>writes</em> are not
 * supported.</p>
 *
 * <h2>Bullet id strategy</h2>
 * <p>Ids are {@code int}, per-dimension, monotonically increasing from 1 and
 * never reused. Reuse is avoided so that clients never match a new bullet's
 * spawn packet to a stale destroy packet by id. When the counter approaches
 * {@link Integer#MAX_VALUE} a {@code WARN} is logged and the counter wraps back
 * to 1.</p>
 */
public final class BulletManager {

    /** Per-dimension instance registry; weak keys allow unload GC, synchronized for get-or-create. */
    private static final Map<Level, BulletManager> MANAGERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Every live manager, including the headless ones constructed directly by
     * tests. Weak keys: a manager disappears together with its {@link Level}
     * (or with the test that created it), so the per-owner budget never keeps
     * a world alive and never needs an explicit shutdown hook.
     */
    private static final Map<BulletManager, Boolean> ALL_MANAGERS =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** When the id counter reaches this value a warning is logged and it wraps back to 1. */
    private static final int ID_WRAP_THRESHOLD = Integer.MAX_VALUE - 1000;

    /** All active bullets indexed by id (thread-safe). */
    private final Map<Integer, BulletRecord> bulletsById = new ConcurrentHashMap<>();

    /**
     * Coarse grid cell size in blocks for the per-dimension spatial index.
     */
    static final int GRID_CELL_SIZE = 64;

    /**
     * Maximum number of grid cells a single range query walks before falling
     * back to iterating the non-empty cells directly (guards huge radii).
     */
    private static final long MAX_CELL_SCAN = 4096L;

    /**
     * Per-dimension coarse grid of active bullets: a bullet is present in the
     * bucket of the 64×64 block cell containing its current position. Buckets
     * are keyed by a packed (cellX, cellZ) long. Kept consistent by
     * {@link #addBullet}, {@link #removeBullet} and the position-change listener
     * attached to each registered {@link BulletRecord}.
     *
     * <p>A range query only visits non-empty cells intersecting the requested
     * square instead of the fixed {@code (2r+1)^2} chunk-bucket window.</p>
     *
     * <p><b>Concurrency:</b> every index mutation happens on the server's main
     * thread; the concurrent maps keep the per-tick read-only sync pass weakly
     * consistent.</p>
     */
    private final Map<Long, Set<BulletRecord>> bulletsByCell =
            new ConcurrentHashMap<>();

    /**
     * Active bullets per owner UUID in this dimension, maintained incrementally
     * on add/remove. The per-player budget itself is shared across every
     * dimension: see {@link #totalOwnedBullets(UUID)}. Entries are dropped when
     * the last bullet of that owner in this dimension is removed and when the
     * owner logs out (their in-flight bullets are evicted, see
     * {@link #evictBulletsOwnedBy(UUID)}).
     */
    private final Map<UUID, Integer> bulletCountByOwner = new ConcurrentHashMap<>();

    /** Monotonic per-dimension id counter; starts at 1, guarded by synchronization in {@link #nextBulletId}. */
    private int nextId = 1;

    /** Dimension key retained for logging only (never holds a {@link Level} reference). */
    private final ResourceKey<Level> dimensionKey;

    /**
     * Package-private: constructed only via {@link #get(Level)} (production)
     * and directly by the headless unit tests in this package.
     */
    BulletManager(ResourceKey<Level> dimensionKey) {
        this.dimensionKey = dimensionKey;
        ALL_MANAGERS.put(this, Boolean.TRUE);
    }

    /**
     * Returns the number of active bullets owned by {@code owner} across every
     * live dimension. The per-player budget is global: a player may hold at
     * most the configured limit in total, no matter how many dimensions the
     * bullets are spread over.
     */
    private static int totalOwnedBullets(UUID owner) {
        int total = 0;
        for (BulletManager manager : snapshotManagers()) {
            total += manager.bulletCountByOwner.getOrDefault(owner, 0);
        }
        return total;
    }

    /** Snapshot of every live manager; weak keys are resolved under the map lock. */
    private static List<BulletManager> snapshotManagers() {
        synchronized (ALL_MANAGERS) {
            return new ArrayList<>(ALL_MANAGERS.keySet());
        }
    }

    /**
     * Returns the {@code BulletManager} for the given dimension, creating it on
     * first access.
     *
     * <p>Thread-safe: the get-or-create compound operation is guarded by the
     * synchronized per-dimension map.</p>
     *
     * @param level the dimension to look up (server or client)
     * @return the manager owning all bullets in that dimension
     */
    public static BulletManager get(Level level) {
        synchronized (MANAGERS) {
            BulletManager mgr = MANAGERS.get(level);
            if (mgr == null) {
                mgr = new BulletManager(level.dimension());
                MANAGERS.put(level, mgr);
            }
            return mgr;
        }
    }

    /**
     * Returns the already-existing {@code BulletManager} for the given
     * dimension, or {@code null} if no manager has been created for that
     * dimension yet.
     *
     * <p>Unlike {@link #get(Level)}, this method never creates a new
     * instance. It is intended for lookups that must not have the side effect
     * of instantiating a manager — most notably dimension-unload handling,
     * where creating a manager for an already-unloading dimension would be
     * wasteful and semantically wrong (the manager would be immediately
     * discarded by the {@link WeakHashMap} once the {@link Level} is
     * released).</p>
     *
     * <p>Thread-safe: the lookup is guarded by the same per-dimension map
     * lock as {@link #get(Level)}.</p>
     *
     * @param level the dimension to look up
     * @return the existing manager for that dimension, or {@code null}
     */
    @Nullable
    public static BulletManager getExisting(Level level) {
        synchronized (MANAGERS) {
            return MANAGERS.get(level);
        }
    }

    /**
     * Returns the client-side {@link BulletRenderManager} for the given
     * dimension.
     *
     * <p>This is the client-side counterpart to {@link #get(Level)}: where
     * {@code get(level)} returns the server-side logical bullet manager
     * (collision, damage, trajectory), this method returns the client-side
     * render manager (pure visual data — render objects, snapshots, visual
     * hooks). The two are deliberately accessed through the same
     * {@code BulletManager} facade so that third-party code has a single
     * entry point for bullet-related lookups, distinguished by side.</p>
     *
     * <p><strong>Client-only.</strong> Calling this method on the server
     * throws {@link IllegalStateException}. The {@link BulletRenderManager}
     * class lives in the {@code client.render} package and is annotated
     * {@code @EventBusSubscriber(Dist.CLIENT)}; although it is present in
     * the main source set (and therefore on the server classpath), it is
     * only functional on the client. The {@code level.isClientSide()} guard
     * ensures the render manager is never touched on the authoritative
     * server.</p>
     *
     * @param level the client dimension to look up the render manager for
     * @return the client-side bullet render manager singleton
     * @throws IllegalStateException if {@code level} is not client-side
     */
    public static BulletRenderManager getClientLevel(Level level) {
        if (level.isClientSide()) {
            return BulletRenderManager.getInstance();
        }
        throw new IllegalStateException("getClientLevel() is client-side only");
    }

    /**
     * Allocates the next bullet id for this dimension. Ids start at 1 and
     * increase monotonically; when the counter nears
     * {@link Integer#MAX_VALUE} a {@code WARN} is logged and it wraps to 1.
     *
     * <p>The wrap has an extremely small chance of colliding with a still-live
     * bullet id; the design accepts this because the only consequence is a
     * transient client-side visual mismatch, not a server logic error.</p>
     *
     * @return the next unique-per-dimension bullet id
     */
    public synchronized int nextBulletId() {
        int id = nextId;
        if (nextId >= ID_WRAP_THRESHOLD) {
            ModularShoot.LOGGER.warn(
                    "Bullet id counter for dimension {} approaching Integer.MAX_VALUE; wrapping to 1.",
                    dimensionKey.location());
            nextId = 1;
        } else {
            nextId++;
        }
        return id;
    }

    /**
     * Registers a bullet with this dimension's manager.
     *
     * <p>The bullet must already carry a unique id assigned via
     * {@link #nextBulletId()} (or equivalent).</p>
     *
     * <p><b>Budget:</b> before the bullet is added both the
     * per-dimension active-bullet limit and — for owned bullets — the
     * per-player limit are checked against
     * {@link ModularShootCommonConfig}. The per-player limit is a global
     * budget: the owner's bullets in every live dimension are summed, so
     * spreading bullets over several dimensions cannot exceed the limit.
     * Over-limit bullets are rejected (the method returns {@code false}) with
     * a rate-limited WARN; already active bullets and damage they dealt are
     * never touched.</p>
     *
     * @param bullet the bullet record to register
     * @return {@code true} when the bullet was registered; {@code false} when
     *         the active-bullet budget rejected it
     */
    public boolean addBullet(BulletRecord bullet) {
        Objects.requireNonNull(bullet, "bullet");
        int dimensionLimit = ModularShootCommonConfig.getBulletLimitPerDimension();
        int dimensionCount = bulletsById.size();
        if (dimensionCount >= dimensionLimit) {
            RateLimitedLogger.warn("bullet_budget:dimension:" + dimensionKey.location(),
                    "Bullet rejected: dimension " + dimensionKey.location()
                            + " reached its active-bullet limit of " + dimensionLimit, null);
            return false;
        }
        UUID owner = bullet.getShooter();
        if (owner != null) {
            int playerLimit = ModularShootCommonConfig.getBulletLimitPerPlayer();
            int ownerCount = totalOwnedBullets(owner);
            if (ownerCount >= playerLimit) {
                RateLimitedLogger.warn("bullet_budget:player:" + owner,
                        "Bullet rejected: player " + owner + " reached the active-bullet limit of "
                                + playerLimit + " across all dimensions (attempted in "
                                + dimensionKey.location() + ")", null);
                return false;
            }
        }
        bulletsById.put(bullet.getBulletId(), bullet);
        if (owner != null) {
            bulletCountByOwner.merge(owner, 1, Integer::sum);
        }
        // Attach this manager as the spatial-index listener so any later
        // setPosition (tick advance or a trait hook) keeps the grid buckets
        // consistent, then index the bullet at its initial position.
        bullet.setPositionListener(this::onBulletPositionChanged);
        addToSpatialIndex(bullet, cellKeyOf(bullet.getPosition()));
        return true;
    }

    /**
     * Removes a bullet from this manager by id. The trait
     * {@code ON_REMOVE} hook is fired before the bullet is fully evicted so
     * that callbacks observe a valid record with its snapshot intact.
     *
     * <p>The bullet is first atomically detached from the id index (which
     * guarantees the hook fires exactly once even under concurrent
     * removal), then the {@code ON_REMOVE} callbacks run. The
     * {@code ON_EXPIRE} hook — when applicable — is fired by the caller
     * before invoking this method.</p>
     *
     * @param bulletId id of the bullet to remove
     * @param reason   why the bullet is being removed; passed to the
     *                 {@code ON_REMOVE} hook
     */
    public void removeBullet(int bulletId, RemoveReason reason) {
        BulletRecord bullet = bulletsById.remove(bulletId);
        if (bullet == null) {
            return;
        }
        // Detach the spatial listener and evict from the chunk index before
        // firing ON_REMOVE hooks: a hook may mutate the bullet's position, and
        // we must not re-index an already-removed record.
        bullet.setPositionListener(null);
        removeFromSpatialIndex(bullet, cellKeyOf(bullet.getPosition()));
        UUID owner = bullet.getShooter();
        if (owner != null) {
            bulletCountByOwner.computeIfPresent(owner, (k, v) -> v <= 1 ? null : v - 1);
        }
        BulletHookInvoker.fireOnRemove(bullet, reason);
    }

    /**
     * Returns the number of active bullets currently owned by the given player
     * UUID across every live dimension (the per-player budget is global).
     *
     * @param owner the shooter UUID
     * @return the active owned-bullet count across all dimensions (0 when none)
     */
    public int getActiveBulletCount(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        return totalOwnedBullets(owner);
    }

    /**
     * Returns the total number of active bullets in this dimension.
     *
     * @return the active bullet count
     */
    public int getActiveBulletCount() {
        return bulletsById.size();
    }

    /**
     * Evicts every active bullet owned by the given player from this manager
     * (used on logout so the per-owner budget accounting is reclaimed).
     *
     * @param owner the owner UUID
     * @return the number of bullets removed
     */
    public int evictBulletsOwnedBy(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        int removed = 0;
        for (BulletRecord bullet : getAllBullets()) {
            if (owner.equals(bullet.getShooter()) && bulletsById.containsKey(bullet.getBulletId())) {
                removeBullet(bullet.getBulletId(), RemoveReason.MANUAL);
                removed++;
            }
        }
        bulletCountByOwner.remove(owner);
        return removed;
    }

    /**
     * Evicts the given player's active bullets across every live manager
     * (every loaded dimension) and releases their per-owner budget accounting
     * (called on logout).
     *
     * @param owner the owner UUID
     * @return the number of bullets removed
     */
    public static int evictBulletsOwnedByEverywhere(UUID owner) {
        Objects.requireNonNull(owner, "owner");
        int removed = 0;
        for (BulletManager manager : snapshotManagers()) {
            removed += manager.evictBulletsOwnedBy(owner);
        }
        return removed;
    }

    /**
     * Evicts every bullet currently tracked by this manager, firing the
     * {@code ON_REMOVE} hook for each with the supplied reason.
     *
     * <p>Used primarily on dimension unload (with
     * {@link RemoveReason#DIMENSION_UNLOAD}) to ensure every bullet's
     * {@code ON_REMOVE} cleanup callbacks run before the manager is
     * garbage-collected along with its {@link Level}. Without this explicit
     * eviction the {@code WeakHashMap} would silently reclaim the manager
     * and the {@code ON_REMOVE} hook would never fire for the
     * dimension-unload reason, leaking any resources held by listeners
     * (particle systems, external mod state records, etc.).</p>
     *
     * <p>Iterates over a defensive snapshot from {@link #getAllBullets()}, so
     * removals during iteration are safe (each {@link #removeBullet} call
     * mutates the underlying map, but the snapshot is an independent copy —
     * see iteration-safety notes in {@link BulletTickHandler}).</p>
     *
     * @param reason the reason passed to each bullet's {@code ON_REMOVE} hook
     */
    public void evictAll(RemoveReason reason) {
        Collection<BulletRecord> bullets = getAllBullets();
        for (BulletRecord bullet : bullets) {
            removeBullet(bullet.getBulletId(), reason);
        }
    }

    /**
     * Removes every bullet currently tracked by this manager, firing the
     * {@code ON_REMOVE} hook for each with {@link RemoveReason#MANUAL}.
     *
     * <p>This is the public batch-cleanup API intended for administrative
     * commands and scripted clear-all operations. It delegates to
     * {@link #evictAll(RemoveReason)} with {@code MANUAL} so that every
     * bullet's {@code ON_REMOVE} cleanup callbacks run before eviction,
     * preventing resource leaks in listeners.</p>
     *
     * <p>This reason is never produced by the normal flight simulation path;
     * it is reserved for explicit API or command-driven removal.</p>
     */
    public void clearAll() {
        evictAll(RemoveReason.MANUAL);
    }

    /**
     * Looks up a bullet by id.
     *
     * @param id the bullet id
     * @return the matching record, or {@code null} if no live bullet has that id
     */
    @Nullable
    public BulletRecord getBulletById(int id) {
        return bulletsById.get(id);
    }

    /**
     * Returns a live, read-only view of all active bullets for iteration.
     *
     * <p>Unlike {@link #getAllBullets()} this does <em>not</em> take a
     * defensive copy — the returned collection is unmodifiable (remove/clear
     * throw {@link UnsupportedOperationException}), and iteration remains
     * weakly consistent across concurrent modification (the underlying
     * {@link ConcurrentHashMap} iterators are weakly consistent): removals
     * during iteration never throw, and entries <em>added</em> during
     * iteration may or may not be observed by the same pass. Intended for
     * read-only passes such as the per-tick sync broadcast, which never
     * removes bullets while iterating.</p>
     *
     * @return an unmodifiable live view of the bullet id index values
     */
    public Collection<BulletRecord> getActiveBullets() {
        return Collections.unmodifiableCollection(bulletsById.values());
    }

    /**
     * Returns a point-in-time unmodifiable snapshot of all active bullets in
     * this dimension.
     *
     * <p>A defensive copy is taken so callers may iterate safely even while the
     * tick loop mutates the underlying set.</p>
     *
     * @return an unmodifiable collection of every currently active bullet
     */
    public Collection<BulletRecord> getAllBullets() {
        return Collections.unmodifiableList(new ArrayList<>(bulletsById.values()));
    }

    // --- Spatial index --------------------------------

    /**
     * Returns every active bullet whose current position lies within the given
     * radius of {@code center}, using Chebyshev (chessboard) distance in the
     * horizontal plane — {@code max(|dx|, |dz|)} — matching the square shape of
     * a player's chunk tracking view (the same metric
     * {@link org.yanbwe.modularshoot.network.BulletSyncService} uses to cull
     * per player). The vertical axis is intentionally excluded.
     *
     * <p>The query walks the coarse 64-block grid cells that
     * intersect the requested square and skips empty cells; it no longer scans
     * a fixed {@code (2r+1)^2} chunk window. Candidates are filtered by exact
     * Chebyshev distance and the result is stably ordered by bullet id so
     * packet composition is deterministic.</p>
     *
     * @param center the query center, typically the player's position
     * @param radius the cull radius in blocks (Chebyshev, horizontal)
     * @return an unmodifiable, bullet-id-ordered list of bullets within the radius
     */
    public List<BulletRecord> getActiveBulletsInRange(Vec3 center, double radius) {
        if (Double.isNaN(radius) || radius < 0.0) {
            return List.of();
        }
        // Collect only the ids of bullets that pass the exact distance test.
        // Sorting primitive ints and resolving the records through bulletsById
        // afterwards is several times cheaper than sorting BulletRecord
        // references with a comparator on this per-tick, per-player hot path.
        int[] hitIds = new int[32];
        int hitCount = 0;
        int minCellX = cellCoord(center.x - radius);
        int maxCellX = cellCoord(center.x + radius);
        int minCellZ = cellCoord(center.z - radius);
        int maxCellZ = cellCoord(center.z + radius);
        long spanX = (long) maxCellX - (long) minCellX + 1L;
        long spanZ = (long) maxCellZ - (long) minCellZ + 1L;
        boolean scanAllNonEmpty = radius == Double.POSITIVE_INFINITY
                || spanX <= 0L || spanZ <= 0L
                || spanX > Integer.MAX_VALUE || spanZ > Integer.MAX_VALUE
                || spanX * spanZ > MAX_CELL_SCAN;
        if (scanAllNonEmpty) {
            for (Set<BulletRecord> bucket : bulletsByCell.values()) {
                for (BulletRecord bullet : bucket) {
                    if (isWithinChebyshevRadius(bullet.getPosition(), center, radius)) {
                        if (hitCount == hitIds.length) {
                            hitIds = Arrays.copyOf(hitIds, hitIds.length * 2);
                        }
                        hitIds[hitCount++] = bullet.getBulletId();
                    }
                }
            }
        } else {
            for (int cx = minCellX; cx <= maxCellX; cx++) {
                for (int cz = minCellZ; cz <= maxCellZ; cz++) {
                    Set<BulletRecord> bucket = bulletsByCell.get(cellKey(cx, cz));
                    if (bucket == null) {
                        continue;
                    }
                    for (BulletRecord bullet : bucket) {
                        if (isWithinChebyshevRadius(bullet.getPosition(), center, radius)) {
                            if (hitCount == hitIds.length) {
                                hitIds = Arrays.copyOf(hitIds, hitIds.length * 2);
                            }
                            hitIds[hitCount++] = bullet.getBulletId();
                        }
                    }
                }
            }
        }
        if (hitCount == 0) {
            return List.of();
        }
        Arrays.sort(hitIds, 0, hitCount);
        List<BulletRecord> result = new ArrayList<>(hitCount);
        for (int i = 0; i < hitCount; i++) {
            BulletRecord bullet = bulletsById.get(hitIds[i]);
            if (bullet != null) {
                result.add(bullet);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Position-change callback attached to each registered {@link BulletRecord}.
     * When a bullet crosses a grid-cell boundary its bucket is updated so the
     * spatial index stays consistent regardless of which caller moved it.
     *
     * @param bullet the bullet whose position changed
     * @param oldPos the previous position
     * @param newPos the new position
     */
    private void onBulletPositionChanged(BulletRecord bullet, Vec3 oldPos, Vec3 newPos) {
        long oldKey = cellKeyOf(oldPos);
        long newKey = cellKeyOf(newPos);
        if (oldKey != newKey) {
            removeFromSpatialIndex(bullet, oldKey);
            addToSpatialIndex(bullet, newKey);
        }
    }

    /** Inserts a bullet into the bucket for the given grid cell key. */
    private void addToSpatialIndex(BulletRecord bullet, long cellKey) {
        bulletsByCell.computeIfAbsent(cellKey, k -> ConcurrentHashMap.newKeySet()).add(bullet);
    }

    /** Evicts a bullet from the bucket for the given grid cell key, pruning empty buckets. */
    private void removeFromSpatialIndex(BulletRecord bullet, long cellKey) {
        Set<BulletRecord> bucket = bulletsByCell.get(cellKey);
        if (bucket != null) {
            bucket.remove(bullet);
            if (bucket.isEmpty()) {
                bulletsByCell.remove(cellKey, bucket);
            }
        }
    }

    /** Grid cell coordinate (block coordinate floor-divided by the cell size). */
    private static int cellCoord(double blockCoord) {
        return (int) Math.floorDiv((long) Math.floor(blockCoord), (long) GRID_CELL_SIZE);
    }

    /** Packs a grid cell coordinate pair into a long key. */
    private static long cellKey(int cellX, int cellZ) {
        return ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
    }

    /** Packed grid cell key for a world position. */
    private static long cellKeyOf(Vec3 pos) {
        return cellKey(cellCoord(pos.x), cellCoord(pos.z));
    }

    /** Chebyshev horizontal-distance test matching the sync service's culling metric. */
    private static boolean isWithinChebyshevRadius(Vec3 pos, Vec3 center, double radius) {
        double dx = Math.abs(center.x - pos.x);
        double dz = Math.abs(center.z - pos.z);
        return Math.max(dx, dz) <= radius;
    }

    // --- Test support (package-private) ---------------------------------

    /**
     * Package-private read-only view of the coarse-grid spatial index (packed
     * cell key → bullet bucket). Exposed only so the headless unit tests can
     * verify the index invariant "each live bullet appears in exactly one
     * bucket" directly against the internal structure.
     */
    Map<Long, Set<BulletRecord>> getSpatialIndex() {
        return Collections.unmodifiableMap(bulletsByCell);
    }

    /** Package-private: packed grid cell key for tests. */
    static long cellKeyForTests(double x, double z) {
        return cellKeyOf(new Vec3(x, 0.0, z));
    }

    /** Package-private: per-owner counter map of this dimension for tests. */
    Map<UUID, Integer> getOwnerCountsForTests() {
        return Collections.unmodifiableMap(bulletCountByOwner);
    }

    /** Package-private: number of live managers tracked for the global owner budget (tests). */
    static int liveManagerCountForTests() {
        return snapshotManagers().size();
    }

}
