package org.yanbwe.modularshoot.support;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.yanbwe.modularshoot.datapack.RegistrationCoordinator;
import org.yanbwe.modularshoot.registry.DefinitionResolver;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.binding.GunItemBindingRegistry;
import org.yanbwe.modularshoot.registry.binding.PluginItemBindingRegistry;

/**
 * 每个测试方法结束后的全局状态恢复扩展，经 JUnit ServiceLoader 自动启用。
 *
 * <p>恢复两类进程级注册状态到本测试开始前的快照：Java API 定义注册
 * （枪械/插件等 {@link DefinitionResolver.Kind}，含 provider）与物品绑定
 * Java API 注册（枪械/插件），并清除反作弊连续失配计数。定义与绑定条目
 * 通过各自公开的注册句柄或内部注销入口移除；测试前已存在的条目保持不变。</p>
 *
 * <p>内建注册表（物品/数据组件/属性/附件类型）由 {@link TestRegistryAccess}
 * 管理的框架夹具填充，测试类之间由 Gradle 的 forkEvery=1 隔离；这里不改写
 * 内建注册表本身，避免破坏夹具的静态注册标记。</p>
 */
public final class TestIsolationExtension implements BeforeEachCallback, AfterEachCallback {

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create("modularshoot-test-isolation");
    private static final String SNAPSHOT_KEY = "snapshot";

    private record Snapshot(
            Map<DefinitionResolver.Kind<?>, Map<ResourceLocation, Object>> javaDefinitions,
            Map<DefinitionResolver.Kind<?>, List<Object>> providers,
            Map<ResourceLocation, Object> gunBindings,
            Map<ResourceLocation, Object> pluginBindings) {
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        context.getStore(NAMESPACE).put(SNAPSHOT_KEY, snapshot());
    }

    @Override
    public void afterEach(ExtensionContext context) {
        Snapshot baseline = context.getStore(NAMESPACE).remove(SNAPSHOT_KEY, Snapshot.class);
        if (baseline != null) {
            restoreApiState(baseline);
        }
        clearAntiCheatState();
    }

    private static Snapshot snapshot() {
        Map<DefinitionResolver.Kind<?>, Map<ResourceLocation, Object>> javaDefinitions = new IdentityHashMap<>();
        Map<DefinitionResolver.Kind<?>, List<Object>> providers = new IdentityHashMap<>();
        for (DefinitionResolver.Kind<?> kind : DefinitionResolver.kinds()) {
            Map<ResourceLocation, Object> values = new LinkedHashMap<>();
            Map<?, ?> javaApi = (Map<?, ?>) getField(kind, "javaApi");
            for (Map.Entry<?, ?> entry : javaApi.entrySet()) {
                values.put((ResourceLocation) entry.getKey(), getField(entry.getValue(), "value"));
            }
            javaDefinitions.put(kind, values);
            List<?> currentProviders = (List<?>) getField(kind, "providers");
            providers.put(kind, new ArrayList<>(currentProviders));
        }
        return new Snapshot(javaDefinitions, providers,
                bindingMap(GunItemBindingRegistry.class), bindingMap(PluginItemBindingRegistry.class));
    }

    private static Map<ResourceLocation, Object> bindingMap(Class<?> registryClass) {
        Object index = getStaticField(registryClass, "INDEX");
        Map<?, ?> bindings = (Map<?, ?>) getField(index, "javaApiBindings");
        Map<ResourceLocation, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : bindings.entrySet()) {
            copy.put((ResourceLocation) entry.getKey(), entry.getValue());
        }
        return copy;
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void restoreApiState(Snapshot baseline) {
        for (DefinitionResolver.Kind<?> kind : DefinitionResolver.kinds()) {
            Map<ResourceLocation, Object> original = baseline.javaDefinitions().getOrDefault(kind, Map.of());
            Map<ResourceLocation, Object> current = (Map<ResourceLocation, Object>) getField(kind, "javaApi");
            for (Map.Entry<ResourceLocation, Object> entry : new ArrayList<>(current.entrySet())) {
                Object originalValue = original.get(entry.getKey());
                Object currentValue = getField(entry.getValue(), "value");
                if (originalValue == null || originalValue != currentValue) {
                    Object handle = getField(entry.getValue(), "handle");
                    if (handle instanceof RegistrationHandle registration) {
                        registration.unregister();
                    }
                }
            }
            for (Map.Entry<ResourceLocation, Object> entry : original.entrySet()) {
                Object currentEntry = current.get(entry.getKey());
                if (currentEntry != null && getField(currentEntry, "value") == entry.getValue()) {
                    continue;
                }
                if (currentEntry != null) {
                    Object handle = getField(currentEntry, "handle");
                    if (handle instanceof RegistrationHandle registration) {
                        registration.unregister();
                    }
                }
                DefinitionResolver.registerJavaApi((DefinitionResolver.Kind) kind, entry.getKey(), entry.getValue());
            }

            List<Object> originalProviders = baseline.providers().getOrDefault(kind, List.of());
            List<?> currentProviders = (List<?>) getField(kind, "providers");
            for (Object provider : new ArrayList<>(currentProviders)) {
                if (!containsIdentity(originalProviders, provider)) {
                    Object handle = getField(provider, "handle");
                    if (handle instanceof RegistrationHandle registration) {
                        registration.unregister();
                    }
                }
            }
            for (Object provider : originalProviders) {
                if (!containsIdentity(currentProviders, provider)) {
                    Object origin = getField(provider, "origin");
                    Supplier source = (Supplier) getField(provider, "source");
                    DefinitionResolver.registerProvider((DefinitionResolver.Kind) kind, origin, source);
                }
            }
        }
        restoreBindings(GunItemBindingRegistry.class, baseline.gunBindings(), (ResourceKey) ModularShootRegistries.GUN_ITEMS_KEY);
        restoreBindings(PluginItemBindingRegistry.class, baseline.pluginBindings(), (ResourceKey) ModularShootRegistries.PLUGIN_ITEMS_KEY);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private static void restoreBindings(Class<?> registryClass, Map<ResourceLocation, Object> baseline, ResourceKey registryKey) {
        Object index = getStaticField(registryClass, "INDEX");
        Map<ResourceLocation, Object> current = (Map<ResourceLocation, Object>) getField(index, "javaApiBindings");
        Method unregister;
        Method register;
        try {
            unregister = index.getClass().getDeclaredMethod("unregister", ResourceLocation.class, Object.class);
            register = index.getClass().getDeclaredMethod("register", ResourceLocation.class, Object.class);
            unregister.setAccessible(true);
            register.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法访问绑定索引的注销入口", e);
        }
        for (Map.Entry<ResourceLocation, Object> entry : new ArrayList<>(current.entrySet())) {
            Object originalValue = baseline.get(entry.getKey());
            if (originalValue != entry.getValue()) {
                invoke(unregister, index, entry.getKey(), entry.getValue());
                RegistrationCoordinator.releaseJavaApiRegistered(registryKey, entry.getKey());
            }
        }
        for (Map.Entry<ResourceLocation, Object> entry : baseline.entrySet()) {
            Object currentValue = current.get(entry.getKey());
            if (currentValue != entry.getValue()) {
                if (currentValue != null) {
                    invoke(unregister, index, entry.getKey(), currentValue);
                    RegistrationCoordinator.releaseJavaApiRegistered(registryKey, entry.getKey());
                }
                invoke(register, index, entry.getKey(), entry.getValue());
            }
        }
    }

    private static boolean containsIdentity(List<?> list, Object value) {
        for (Object item : list) {
            if (item == value) {
                return true;
            }
        }
        return false;
    }

    private static void clearAntiCheatState() {
        try {
            Class<?> type = Class.forName("org.yanbwe.modularshoot.shooting.ModifierVersionAntiCheat");
            Method clear = type.getDeclaredMethod("clearAllForTests");
            clear.setAccessible(true);
            clear.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法清理反作弊测试状态", e);
        }
    }

    private static Field findField(Class<?> type, String name) {
        Class<?> current = type;
        while (current != null) {
            try {
                Field field = current.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new IllegalStateException("缺少字段 " + type.getName() + "#" + name);
    }

    private static Object getField(Object target, String name) {
        try {
            return findField(target.getClass(), name).get(target);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法读取字段 " + name, e);
        }
    }

    private static Object getStaticField(Class<?> type, String name) {
        try {
            return findField(type, name).get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法读取静态字段 " + type.getName() + "#" + name, e);
        }
    }

    private static void invoke(Method method, Object target, Object... args) {
        try {
            method.invoke(target, args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法调用 " + method.getName(), e);
        }
    }
}
