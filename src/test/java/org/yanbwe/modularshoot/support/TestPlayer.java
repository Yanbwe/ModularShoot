package org.yanbwe.modularshoot.support;

import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.profiling.ActiveProfiler;
import net.minecraft.util.valueproviders.ConstantInt;
import net.minecraft.world.Difficulty;
import net.minecraft.world.TickRateManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.item.alchemy.PotionBrewing;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkSource;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.entity.LevelEntityGetter;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.level.storage.WritableLevelData;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.ticks.LevelTickAccess;
import net.minecraft.world.scores.Scoreboard;
import org.jetbrains.annotations.Nullable;

/**
 * 测试用玩家夹具：返回真实的 {@link Player} 子类，其 {@link Level} 暴露调用方
 * 传入的 {@link RegistryAccess}，供依赖玩家上下文或注册表访问的测试直接使用。
 */
public final class TestPlayer {

    private TestPlayer() {
    }

    /** 用全新的 {@link TestRegistryAccess} 创建玩家。 */
    public static Player create() {
        return create(TestRegistryAccess.create());
    }

    /** 用给定注册表访问器创建带随机 UUID 的玩家。 */
    public static Player create(RegistryAccess access) {
        return create(access, UUID.randomUUID(), "test_player");
    }

    /**
     * 用给定注册表访问器、UUID 与名称创建玩家。
     *
     * @throws IllegalStateException 注册表访问器缺少 {@code minecraft:damage_type} 时，
     *                               提示先用 {@link TestRegistryAccess#create()} 创建
     */
    public static Player create(RegistryAccess access, UUID id, String name) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        if (access.registry(Registries.DAMAGE_TYPE).isEmpty()) {
            throw new IllegalStateException(
                    "TestPlayer 需要包含 minecraft:damage_type 的 RegistryAccess。初始化步骤："
                            + "调用 TestRegistryAccess.create()（会执行 Bootstrap.bootStrap()、"
                            + "GameData.unfreezeData() 并注册全部原版伤害类型），"
                            + "再把返回值传给 TestPlayer.create(access)。");
        }
        return new StubPlayer(new StubLevel(access), id, name);
    }

    /**
     * Creates a test player that reports itself as the local client player and
     * uses a client-side level view. This exercises client-only read paths
     * without constructing a real {@code LocalPlayer} or a rendering client.
     */
    public static Player createLocalClient(RegistryAccess access) {
        Objects.requireNonNull(access, "access");
        if (access.registry(Registries.DAMAGE_TYPE).isEmpty()) {
            throw new IllegalStateException("TestPlayer 需要包含 minecraft:damage_type 的 RegistryAccess");
        }
        return new StubPlayer(new StubLevel(access, true), UUID.randomUUID(), "test_client_player", true);
    }

    /** 仅 {@code Level} 构造读取 {@code coordinateScale}，用直接持有者包装最小维度类型。 */
    private static DimensionType bareDimensionType() {
        return new DimensionType(
                OptionalLong.empty(),
                false,
                true,
                false,
                false,
                1.0,
                false,
                false,
                -64,
                384,
                384,
                BlockTags.INFINIBURN_OVERWORLD,
                ResourceLocation.withDefaultNamespace("overworld_effects"),
                0.0F,
                new DimensionType.MonsterSettings(false, false, ConstantInt.of(0), 0));
    }

    /** 最小 {@link WritableLevelData} 桩，玩家测试不读取其中的值。 */
    private static final class StubLevelData implements WritableLevelData {
        @Override
        public BlockPos getSpawnPos() {
            return BlockPos.ZERO;
        }

        @Override
        public float getSpawnAngle() {
            return 0.0F;
        }

        @Override
        public long getGameTime() {
            return 0L;
        }

        @Override
        public long getDayTime() {
            return 0L;
        }

        @Override
        public boolean isThundering() {
            return false;
        }

        @Override
        public boolean isRaining() {
            return false;
        }

        @Override
        public void setRaining(boolean raining) {
        }

        @Override
        public boolean isHardcore() {
            return false;
        }

        @Override
        public GameRules getGameRules() {
            return new GameRules();
        }

        @Override
        public Difficulty getDifficulty() {
            return Difficulty.PEACEFUL;
        }

        @Override
        public boolean isDifficultyLocked() {
            return false;
        }

        @Override
        public void setSpawn(BlockPos pos, float angle) {
        }
    }

    /**
     * 最小 {@link Level} 子类：只实现抽象成员，注册表访问器由构造参数注入。
     * 供碰撞与伤害测试以真实注册表构造可扩展的关卡桩。
     */
    public static class StubLevel extends Level {
        public StubLevel(RegistryAccess access) {
            this(access, false);
        }

        /** Creates a level stub with the requested client-side view flag. */
        public StubLevel(RegistryAccess access, boolean clientSide) {
            super(new StubLevelData(), Level.OVERWORLD, access,
                    Holder.direct(bareDimensionType()),
                    () -> new ActiveProfiler(() -> 0L, () -> 0, false),
                    clientSide, false, 0L, 0);
        }

        @Override
        public ChunkSource getChunkSource() {
            return null;
        }

        @Override
        public void setDayTimeFraction(float dayTimeFraction) {
        }

        @Override
        public float getDayTimeFraction() {
            return 0.0F;
        }

        @Override
        public float getDayTimePerTick() {
            return 0.0F;
        }

        @Override
        public void gameEvent(Holder<GameEvent> holder, Vec3 vec3, GameEvent.Context context) {
        }

        @Override
        public LevelTickAccess<Block> getBlockTicks() {
            return null;
        }

        @Override
        public LevelTickAccess<Fluid> getFluidTicks() {
            return null;
        }

        @Override
        public void levelEvent(@Nullable Player player, int event, BlockPos pos, int data) {
        }

        @Override
        public List<? extends Player> players() {
            return List.of();
        }

        @Override
        public Holder<Biome> getUncachedNoiseBiome(int x, int y, int z) {
            return null;
        }

        @Override
        public FeatureFlagSet enabledFeatures() {
            return FeatureFlags.DEFAULT_FLAGS;
        }

        @Override
        public float getShade(Direction direction, boolean bl) {
            return 1.0F;
        }

        @Override
        public void setDayTimePerTick(float dayTimePerTick) {
        }

        @Override
        public void sendBlockUpdated(BlockPos pos, BlockState from, BlockState to, int flags) {
        }

        @Override
        public void playSeededSound(@Nullable Player player, double x, double y, double z,
                Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed) {
        }

        @Override
        public void playSeededSound(@Nullable Player player, Entity entity,
                Holder<SoundEvent> sound, SoundSource source, float volume, float pitch, long seed) {
        }

        @Override
        public String gatherChunkSourceStats() {
            return "";
        }

        @Override
        public Entity getEntity(int id) {
            return null;
        }

        @Override
        public TickRateManager tickRateManager() {
            return null;
        }

        @Override
        public MapItemSavedData getMapData(MapId mapId) {
            return null;
        }

        @Override
        public void setMapData(MapId mapId, MapItemSavedData data) {
        }

        @Override
        public MapId getFreeMapId() {
            return null;
        }

        @Override
        public void destroyBlockProgress(int breakerId, BlockPos pos, int progress) {
        }

        @Override
        public Scoreboard getScoreboard() {
            return null;
        }

        @Override
        public RecipeManager getRecipeManager() {
            return null;
        }

        @Override
        protected LevelEntityGetter<Entity> getEntities() {
            return null;
        }

        @Override
        public PotionBrewing potionBrewing() {
            return null;
        }
    }

    /** 最小 {@link Player} 子类：固定非旁观、非创造模式。 */
    private static final class StubPlayer extends Player {
        private final boolean localPlayer;

        StubPlayer(Level level, UUID id, String name) {
            this(level, id, name, false);
        }

        StubPlayer(Level level, UUID id, String name, boolean localPlayer) {
            super(level, BlockPos.ZERO, 0.0F, new GameProfile(id, name));
            this.localPlayer = localPlayer;
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isCreative() {
            return false;
        }

        @Override
        public boolean isLocalPlayer() {
            return localPlayer;
        }
    }
}
