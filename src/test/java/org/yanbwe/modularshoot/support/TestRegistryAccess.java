package org.yanbwe.modularshoot.support;

import com.mojang.serialization.Lifecycle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.damagesource.DamageScaling;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.item.Item;
import net.neoforged.fml.loading.LoadingModList;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.BooleanAttribute;
import net.neoforged.neoforge.common.PercentageAttribute;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.BaseMappedRegistry;
import net.neoforged.neoforge.registries.GameData;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginData;
import org.yanbwe.modularshoot.item.GunItem;
import org.yanbwe.modularshoot.item.ModularShootItems;
import org.yanbwe.modularshoot.item.PluginItem;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginTypeDefinition;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.Trait;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.registry.binding.GunItemBinding;
import org.yanbwe.modularshoot.registry.binding.PluginItemBinding;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.shooter.ShooterDefinition;
import org.yanbwe.modularshoot.registry.variant.VariantDefinition;
import org.yanbwe.modularshoot.state.StateDefinition;
import org.yanbwe.modularshoot.state.ModularShootAttachmentTypes;
import org.yanbwe.modularshoot.state.PlayerStateData;

/**
 * 测试用 {@link RegistryAccess}：包含 bootstrap 后的原版注册表、伤害类型注册表，
 * 以及 ModularShoot 的十个独立可变数据包注册表。
 *
 * <p>每次 {@link #create()} 都创建全新的框架注册表，测试间互不污染。
 * 通过 {@link #register(ResourceKey, ResourceLocation, Object)} 或各类型访问器
 * 向当前测试的注册表写入定义。</p>
 */
public final class TestRegistryAccess implements RegistryAccess {

    private static boolean bootstrapped;
    private static boolean componentsRegistered;

    private final MappedRegistry<GunDefinition> guns = new MappedRegistry<>(
            ModularShootRegistries.GUNS_KEY, Lifecycle.stable());
    private final MappedRegistry<PluginDefinition> plugins = new MappedRegistry<>(
            ModularShootRegistries.PLUGINS_KEY, Lifecycle.stable());
    private final MappedRegistry<PluginTypeDefinition> pluginTypes = new MappedRegistry<>(
            ModularShootRegistries.PLUGIN_TYPES_KEY, Lifecycle.stable());
    private final MappedRegistry<Trait> traits = new MappedRegistry<>(
            ModularShootRegistries.TRAITS_KEY, Lifecycle.stable());
    private final MappedRegistry<StateDefinition> states = new MappedRegistry<>(
            ModularShootRegistries.STATES_KEY, Lifecycle.stable());
    private final MappedRegistry<AttributeMeta> attributeMeta = new MappedRegistry<>(
            ModularShootRegistries.ATTRIBUTE_META_KEY, Lifecycle.stable());
    private final MappedRegistry<VariantDefinition> variants = new MappedRegistry<>(
            ModularShootRegistries.VARIANTS_KEY, Lifecycle.stable());
    private final MappedRegistry<GunItemBinding> gunItems = new MappedRegistry<>(
            ModularShootRegistries.GUN_ITEMS_KEY, Lifecycle.stable());
    private final MappedRegistry<PluginItemBinding> pluginItems = new MappedRegistry<>(
            ModularShootRegistries.PLUGIN_ITEMS_KEY, Lifecycle.stable());
    private final MappedRegistry<ShooterDefinition> shooters = new MappedRegistry<>(
            ModularShootRegistries.SHOOTERS_KEY, Lifecycle.stable());
    private final RegistryAccess delegate;

    private TestRegistryAccess() {
        List<Registry<?>> registries = new ArrayList<>();
        BuiltInRegistries.REGISTRY.stream().forEach(registries::add);
        registries.add(damageTypes());
        registries.add(guns);
        registries.add(plugins);
        registries.add(pluginTypes);
        registries.add(traits);
        registries.add(states);
        registries.add(attributeMeta);
        registries.add(variants);
        registries.add(gunItems);
        registries.add(pluginItems);
        registries.add(shooters);
        this.delegate = new RegistryAccess.ImmutableRegistryAccess(registries);
    }

    /**
     * 创建一份独立的测试注册表视图。
     *
     * @return 包含原版、伤害类型与全部框架注册表的可变测试访问器
     */
    public static TestRegistryAccess create() {
        ensureBootstrapped();
        return new TestRegistryAccess();
    }

    /** 当前测试 JVM 是否已完成原版 bootstrap（用于隔离扩展决定能否访问内建注册表）。 */
    public static synchronized boolean isBootstrapped() {
        return bootstrapped;
    }

    /**
     * 完成原版 bootstrap 并解冻内建注册表；同一测试 JVM 中只执行一次。
     */
    static synchronized void ensureBootstrapped() {
        if (bootstrapped) {
            return;
        }
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        Bootstrap.bootStrap();
        GameData.unfreezeData();
        registerNeoForgeRuntimeRegistries();
        bootstrapped = true;
    }

    /**
     * 补齐无头 JUnit 中缺失的 NeoForge 模组加载期注册内容：
     * {@code neoforge:fluid_type}（含 {@code minecraft:empty}）与三个 NeoForge 属性。
     * {@code Entity} 构造会解析 {@code NeoForgeMod.EMPTY_TYPE}，
     * {@code LivingEntity}/{@code Player} 构造还会解析默认属性表。
     */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void registerNeoForgeRuntimeRegistries() {
        Registry<Registry<?>> registryOfRegistries = (Registry) BuiltInRegistries.REGISTRY;
        ResourceKey<Registry<?>> fluidTypesKey = (ResourceKey) NeoForgeRegistries.Keys.FLUID_TYPES;
        if (registryOfRegistries.getOptional(fluidTypesKey).isEmpty()) {
            try {
                Method unfreeze = BaseMappedRegistry.class.getDeclaredMethod("unfreeze");
                unfreeze.setAccessible(true);
                unfreeze.invoke(BuiltInRegistries.REGISTRY);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(
                        "无法解冻 BuiltInRegistries.REGISTRY 以注册 neoforge:fluid_type", e);
            }
            MappedRegistry<FluidType> fluidTypes = new MappedRegistry<>(
                    NeoForgeRegistries.Keys.FLUID_TYPES, Lifecycle.stable());
            Registry.register(fluidTypes, ResourceLocation.withDefaultNamespace("empty"),
                    new FluidType(FluidType.Properties.create().descriptionId("block.minecraft.air")));
            Registry.register(registryOfRegistries, fluidTypesKey, fluidTypes);
        }

        // NeoForge keeps attachment types in its own registry. The game loads
        // that registry during mod loading; headless tests must publish the same
        // registry object under its key so DeferredHolder.get() can resolve it.
        ResourceKey<Registry<?>> attachmentTypesKey = (ResourceKey) NeoForgeRegistries.Keys.ATTACHMENT_TYPES;
        if (registryOfRegistries.getOptional(attachmentTypesKey).isEmpty()) {
            Registry.register(registryOfRegistries, attachmentTypesKey, NeoForgeRegistries.ATTACHMENT_TYPES);
        }

        Registry<Attribute> attributes = BuiltInRegistries.ATTRIBUTE;
        registerIfAbsent(attributes, "swim_speed",
                new PercentageAttribute("neoforge.swim_speed", 1.0D, 0.0D, 1024.0D));
        registerIfAbsent(attributes, "nametag_distance",
                new RangedAttribute("neoforge.name_tag_distance", 64.0D, 0.0D, 64.0D));
        registerIfAbsent(attributes, "creative_flight",
                new BooleanAttribute("neoforge.creative_flight", false));
    }

    private static void registerIfAbsent(Registry<Attribute> registry, String path, Attribute attribute) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("neoforge", path);
        if (!registry.containsKey(id)) {
            Registry.register(registry, id, attribute);
        }
    }

    /**
     * 将 {@code gun_data}/{@code plugin_data} 注册进内建数据组件注册表，
     * 使 {@link ModularShootDataComponents} 的 {@code DeferredHolder} 能正常绑定。
     *
     * <p>无头 JUnit 不会触发 NeoForge 的 {@code RegisterEvent}，因此夹具按真实
     * 资源位置把两个组件类型写入已解冻的 {@code minecraft:data_component_type}。
     * 组件已存在时跳过，可安全重复调用。</p>
     */
    public static synchronized void ensureComponentsRegistered() {
        ensureBootstrapped();
        if (componentsRegistered) {
            return;
        }
        GameData.unfreezeData();
        registerComponent(ModularShootDataComponents.GUN_DATA.getId(),
                new DataComponentType.Builder<GunData>().persistent(GunData.CODEC).build());
        registerComponent(ModularShootDataComponents.PLUGIN_DATA.getId(),
                new DataComponentType.Builder<PluginData>().persistent(PluginData.CODEC).build());
        try {
            if (ModularShootDataComponents.GUN_DATA.get() == null
                    || ModularShootDataComponents.PLUGIN_DATA.get() == null) {
                throw new IllegalStateException("data component lookup returned null");
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "无法绑定 ModularShoot 数据组件。初始化步骤：1) 调用 TestRegistryAccess.create() "
                            + "完成 Bootstrap.bootStrap() 与 GameData.unfreezeData()；"
                            + "2) 确认 minecraft:data_component_type 中存在 modularshoot:gun_data "
                            + "与 modularshoot:plugin_data。", e);
        }
        componentsRegistered = true;
    }

    private static boolean playerStateAttachmentRegistered;

    /**
     * 把 {@code modularshoot:player_state} 注册进 {@code neoforge:attachment_type}，
     * 让 {@link ModularShootAttachmentTypes#PLAYER_STATE} 在无头 JUnit 中按真实资源位置绑定。
     * 已存在时跳过，可安全重复调用。
     */
    public static synchronized void ensurePlayerStateAttachment() {
        ensureBootstrapped();
        if (playerStateAttachmentRegistered) {
            return;
        }
        ResourceLocation id = ModularShootAttachmentTypes.PLAYER_STATE.getId();
        if (!NeoForgeRegistries.ATTACHMENT_TYPES.containsKey(id)) {
            AttachmentType<PlayerStateData> type = AttachmentType.<PlayerStateData>builder(() -> new PlayerStateData())
                    .serialize(PlayerStateData.CODEC)
                    .copyOnDeath()
                    .build();
            Registry.register(NeoForgeRegistries.ATTACHMENT_TYPES, id, type);
        }
        try {
            if (ModularShootAttachmentTypes.PLAYER_STATE.get() == null) {
                throw new IllegalStateException("attachment lookup returned null");
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "无法绑定 ModularShootAttachmentTypes.PLAYER_STATE。初始化步骤：1) TestRegistryAccess.create()；"
                            + "2) 确认 neoforge:attachment_type 中存在 " + id + "。", e);
        }
        playerStateAttachmentRegistered = true;
    }

    private static boolean frameworkItemsRegistered;

    /**
     * 在无头 JUnit 中按真实资源位置注册 {@code modularshoot:gun}/{@code modularshoot:plugin}
     * 的框架物品，使 {@link ModularShootItems} 的 {@code DeferredItem} 正常绑定。
     * 同时确保数据组件可用。已存在时跳过，可安全重复调用。
     */
    public static synchronized void ensureFrameworkItemsRegistered() {
        ensureComponentsRegistered();
        if (frameworkItemsRegistered) {
            return;
        }
        if (!BuiltInRegistries.ITEM.containsKey(ModularShootItems.GUN_ITEM.getId())) {
            Registry.register(BuiltInRegistries.ITEM, ModularShootItems.GUN_ITEM.getId(),
                    new GunItem(new Item.Properties().stacksTo(1).fireResistant()));
        }
        if (!BuiltInRegistries.ITEM.containsKey(ModularShootItems.PLUGIN_ITEM.getId())) {
            Registry.register(BuiltInRegistries.ITEM, ModularShootItems.PLUGIN_ITEM.getId(),
                    new PluginItem(new Item.Properties().stacksTo(1).fireResistant()));
        }
        try {
            if (ModularShootItems.GUN_ITEM.get() == null || ModularShootItems.PLUGIN_ITEM.get() == null) {
                throw new IllegalStateException("item lookup returned null");
            }
        } catch (RuntimeException e) {
            throw new IllegalStateException(
                    "无法绑定 ModularShootItems 的框架物品。初始化步骤：1) TestRegistryAccess.create()；"
                            + "2) 确认 minecraft:item 中存在 modularshoot:gun 与 modularshoot:plugin。", e);
        }
        frameworkItemsRegistered = true;
    }

    private static <T> void registerComponent(ResourceLocation id, DataComponentType<T> type) {
        if (!BuiltInRegistries.DATA_COMPONENT_TYPE.containsKey(id)) {
            Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id, type);
        }
    }

    /** 向当前测试注册表写入任意框架注册表条目。 */
    public <T> T register(ResourceKey<? extends Registry<T>> key, ResourceLocation id, T value) {
        Registry<T> registry = registryOrThrow(key);
        Registry.register(registry, id, value);
        return value;
    }

    public MappedRegistry<GunDefinition> guns() {
        return guns;
    }

    public MappedRegistry<PluginDefinition> plugins() {
        return plugins;
    }

    public MappedRegistry<PluginTypeDefinition> pluginTypes() {
        return pluginTypes;
    }

    public MappedRegistry<Trait> traits() {
        return traits;
    }

    public MappedRegistry<StateDefinition> states() {
        return states;
    }

    public MappedRegistry<AttributeMeta> attributeMeta() {
        return attributeMeta;
    }

    public MappedRegistry<VariantDefinition> variants() {
        return variants;
    }

    public MappedRegistry<GunItemBinding> gunItems() {
        return gunItems;
    }

    public MappedRegistry<PluginItemBinding> pluginItems() {
        return pluginItems;
    }

    public MappedRegistry<ShooterDefinition> shooters() {
        return shooters;
    }

    @Override
    public <E> Optional<Registry<E>> registry(ResourceKey<? extends Registry<? extends E>> resourceKey) {
        return delegate.registry(resourceKey);
    }

    @Override
    public Stream<RegistryEntry<?>> registries() {
        return delegate.registries();
    }

    /**
     * 构建包含全部原版伤害类型键的 {@code minecraft:damage_type} 注册表；
     * {@code Level} 构造时通过 {@code DamageSources} 立即解析这些键。
     */
    @SuppressWarnings("unchecked")
    private static Registry<DamageType> damageTypes() {
        MappedRegistry<DamageType> registry = new MappedRegistry<>(
                Registries.DAMAGE_TYPE, Lifecycle.stable());
        for (Field field : DamageTypes.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers())
                    && ResourceKey.class.isAssignableFrom(field.getType())) {
                try {
                    ResourceKey<DamageType> key = (ResourceKey<DamageType>) field.get(null);
                    Registry.register(registry, key, new DamageType(
                            key.location().getPath(), DamageScaling.NEVER, 0.0F));
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("无法读取原版伤害类型键", e);
                }
            }
        }
        return registry;
    }
}
