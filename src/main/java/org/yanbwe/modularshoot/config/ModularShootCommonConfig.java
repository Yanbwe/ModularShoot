package org.yanbwe.modularshoot.config;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Common-side {@link ModConfigSpec} — {@code modularshoot-common.toml}.
 *
 * <p>Holds the server-side tuning knobs: the distance bands and per-band
 * update intervals of the incremental bullet delta sync, the periodic
 * force-full-sync interval, the active-bullet limits and maximum lifetime,
 * and the strict datapack validation switch. All values are
 * server-authoritative; clients need no matching values.</p>
 *
 * <p>Registered with {@link net.neoforged.fml.config.ModConfig.Type#COMMON}
 * in the common mod constructor; live values are read through
 * {@code ModConfigSpec.ConfigValue#get()}, so edits take effect without a
 * restart.</p>
 *
 * <p>This class is not instantiable.</p>
 *
 * @see org.yanbwe.modularshoot.network.BulletDeltaQuantizer
 */
public final class ModularShootCommonConfig {

    /** The built common config spec, registered via {@code ModContainer#registerConfig}. */
    public static final ModConfigSpec SPEC;

    /** Close-band radius (blocks): bullets inside may send a delta every tick. */
    private static final ModConfigSpec.DoubleValue CLOSE_DISTANCE;

    /** Mid-band radius (blocks): bullets between close and mid use the mid interval. */
    private static final ModConfigSpec.DoubleValue MID_DISTANCE;

    /** Minimum ticks between delta updates for mid-band bullets. */
    private static final ModConfigSpec.IntValue MID_INTERVAL_TICKS;

    /** Minimum ticks between delta updates for bullets beyond the mid band. */
    private static final ModConfigSpec.IntValue FAR_INTERVAL_TICKS;

    /** Ticks between periodic force-full-sync (drift recovery) packets. */
    private static final ModConfigSpec.LongValue FULL_SYNC_INTERVAL_TICKS;

    /** Maximum number of active bullets allowed in one dimension. */
    private static final ModConfigSpec.IntValue BULLET_LIMIT_PER_DIMENSION;

    /** Maximum number of active bullets allowed per owner player. */
    private static final ModConfigSpec.IntValue BULLET_LIMIT_PER_PLAYER;

    /** Maximum lifetime of a bullet in ticks before it is removed. */
    private static final ModConfigSpec.IntValue BULLET_MAX_LIFETIME_TICKS;

    /** Minimum server ticks between accepted action packets per player. */
    private static final ModConfigSpec.IntValue ACTION_MIN_INTERVAL_TICKS;

    /** Whether unknown datapack JSON fields are reported as errors instead of warnings. */
    private static final ModConfigSpec.BooleanValue STRICT_DATA;

    /** Default active-bullet limit per dimension, used when the config spec is not loaded (headless tests). */
    private static final int DEFAULT_BULLET_LIMIT_PER_DIMENSION = 4096;
    /** Default active-bullet limit per player, used when the config spec is not loaded (headless tests). */
    private static final int DEFAULT_BULLET_LIMIT_PER_PLAYER = 512;
    /** Default maximum bullet lifetime in ticks, used when the config spec is not loaded (headless tests). */
    private static final int DEFAULT_BULLET_MAX_LIFETIME_TICKS = 1200;
    /** Default minimum action-packet interval in ticks, used when the config spec is not loaded (headless tests). */
    private static final int DEFAULT_ACTION_MIN_INTERVAL_TICKS = 2;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        builder.translation("modularshoot.configuration.bulletSync");
        builder.push("bulletSync");

        CLOSE_DISTANCE = builder
                .comment(
                        "Close-band radius in blocks: bullets within this distance of a player",
                        "may send position updates every tick.",
                        "Range 8-128, default 32.")
                .translation("modularshoot.configuration.bulletSync.closeDistance")
                .defineInRange("closeDistance", 32.0, 8.0, 128.0);

        MID_DISTANCE = builder
                .comment(
                        "Mid-band radius in blocks: bullets between closeDistance and this value",
                        "are throttled to midIntervalTicks. Must be >= closeDistance.",
                        "Range 16-256, default 64.")
                .translation("modularshoot.configuration.bulletSync.midDistance")
                .defineInRange("midDistance", 64.0, 16.0, 256.0);

        MID_INTERVAL_TICKS = builder
                .comment(
                        "Minimum server ticks between delta updates for mid-band bullets.",
                        "Range 1-20, default 2.")
                .translation("modularshoot.configuration.bulletSync.midIntervalTicks")
                .defineInRange("midIntervalTicks", 2, 1, 20);

        FAR_INTERVAL_TICKS = builder
                .comment(
                        "Minimum server ticks between delta updates for bullets beyond midDistance.",
                        "Range 1-40, default 4.")
                .translation("modularshoot.configuration.bulletSync.farIntervalTicks")
                .defineInRange("farIntervalTicks", 4, 1, 40);

        FULL_SYNC_INTERVAL_TICKS = builder
                .comment(
                        "Ticks between periodic force-full-sync packets (drift recovery for",
                        "dropped deltas). 100 ticks = 5 seconds.",
                        "Range 20-1200, default 100.")
                .translation("modularshoot.configuration.bulletSync.fullSyncIntervalTicks")
                .defineInRange("fullSyncIntervalTicks", 100L, 20L, 1200L);

        builder.pop();
        builder.translation("modularshoot.configuration.bulletLimits");
        builder.push("bulletLimits");

        BULLET_LIMIT_PER_DIMENSION = builder
                .comment(
                        "Maximum number of active bullets allowed per dimension.",
                        "Shots that would exceed the limit are rejected when added.",
                        "Range 1-65536, default 4096.")
                .translation("modularshoot.configuration.bulletLimits.perDimension")
                .defineInRange("perDimension", 4096, 1, 65536);

        BULLET_LIMIT_PER_PLAYER = builder
                .comment(
                        "Maximum number of active bullets allowed per owner player.",
                        "Shots that would exceed the limit are rejected when added.",
                        "Range 1-65536, default 512.")
                .translation("modularshoot.configuration.bulletLimits.perPlayer")
                .defineInRange("perPlayer", 512, 1, 65536);

        BULLET_MAX_LIFETIME_TICKS = builder
                .comment(
                        "Maximum lifetime of a bullet in ticks.",
                        "Bullets older than this are removed automatically. 1200 ticks = 60 seconds.",
                        "Range 20-72000, default 1200.")
                .translation("modularshoot.configuration.bulletLimits.maxLifetimeTicks")
                .defineInRange("maxLifetimeTicks", 1200, 20, 72000);

        builder.pop();
        builder.translation("modularshoot.configuration.actionThrottle");
        builder.push("actionThrottle");

        ACTION_MIN_INTERVAL_TICKS = builder
                .comment(
                        "Minimum server ticks between accepted ActionC2S packets per player.",
                        "Packets in the same tick as the last accepted action, or closer than this interval,",
                        "are dropped before ActionEvent is posted. Range 1-20, default 2.")
                .translation("modularshoot.configuration.actionThrottle.minIntervalTicks")
                .defineInRange("minIntervalTicks", 2, 1, 20);

        builder.pop();

        STRICT_DATA = builder
                .comment(
                        "Report unknown datapack JSON fields as errors instead of warnings.",
                        "Only affects validation output; normal decoding still uses the codecs.",
                        "Default false.")
                .translation("modularshoot.configuration.strict_data")
                .define("strict_data", false);

        SPEC = builder.build();
    }

    private ModularShootCommonConfig() {
    }

    /** Returns the close-band radius in blocks. */
    public static double getCloseDistance() {
        return CLOSE_DISTANCE.get();
    }

    /** Returns the mid-band radius in blocks (never below the close band). */
    public static double getMidDistance() {
        return Math.max(MID_DISTANCE.get(), getCloseDistance());
    }

    /** Returns the mid-band minimum tick interval between delta updates. */
    public static int getMidIntervalTicks() {
        return MID_INTERVAL_TICKS.get();
    }

    /** Returns the far-band minimum tick interval between delta updates (never below the mid band). */
    public static int getFarIntervalTicks() {
        return Math.max(FAR_INTERVAL_TICKS.get(), getMidIntervalTicks());
    }

    /** Returns the force-full-sync interval in ticks. */
    public static long getFullSyncIntervalTicks() {
        return FULL_SYNC_INTERVAL_TICKS.get();
    }

    /** Returns the maximum number of active bullets allowed per dimension. */
    public static int getBulletLimitPerDimension() {
        return SPEC.isLoaded() ? BULLET_LIMIT_PER_DIMENSION.get() : DEFAULT_BULLET_LIMIT_PER_DIMENSION;
    }

    /** Returns the maximum number of active bullets allowed per owner player. */
    public static int getBulletLimitPerPlayer() {
        return SPEC.isLoaded() ? BULLET_LIMIT_PER_PLAYER.get() : DEFAULT_BULLET_LIMIT_PER_PLAYER;
    }

    /** Returns the maximum lifetime of a bullet in ticks. */
    public static int getBulletMaxLifetimeTicks() {
        return SPEC.isLoaded() ? BULLET_MAX_LIFETIME_TICKS.get() : DEFAULT_BULLET_MAX_LIFETIME_TICKS;
    }

    /**
     * Returns the minimum server ticks between accepted action packets per
     * player. Falls back to the default (2) when the config spec is not loaded
     * (headless unit tests).
     */
    public static int getActionMinIntervalTicks() {
        return SPEC.isLoaded() ? ACTION_MIN_INTERVAL_TICKS.get() : DEFAULT_ACTION_MIN_INTERVAL_TICKS;
    }

    /** Returns whether unknown datapack JSON fields are treated as validation errors. */
    public static boolean isStrictDataEnabled() {
        return STRICT_DATA.get();
    }
}
