package org.yanbwe.modularshoot.mixin;

import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.RegistryDataLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.yanbwe.modularshoot.datapack.DatapackLoadErrors;

/**
 * Narrow mixin on {@code RegistryDataLoader.load} that makes framework
 * datapack registry entries fault-tolerant.
 *
 * <p>Vanilla collects per-entry decoding exceptions into a map, logs them and
 * throws when the map is non-empty. The redirect below replaces only the final
 * {@code Map.isEmpty()} check with {@link DatapackLoadErrors#filter(Map)}:
 * element errors of the ten ModularShoot registries are removed and recorded,
 * while every other registry error remains and is still logged and thrown by
 * vanilla. Successful entries are never touched; a framework registry whose
 * entries all failed stays registered as an empty table. Both initial resource
 * loading and client network synchronisation call this same private method.</p>
 *
 * <p>The injection requires exactly one match ({@code require = 1}) so a
 * future Minecraft change cannot silently disable the filter.</p>
 */
@Mixin(RegistryDataLoader.class)
public abstract class RegistryDataLoaderMixin {

    /**
     * Replaces the error-map emptiness test after {@code logErrors}.
     *
     * @param errors the loader's mutable error map
     * @return whether any non-framework error remains
     */
    @Redirect(
            method = "load(Lnet/minecraft/resources/RegistryDataLoader$LoadingFunction;Lnet/minecraft/core/RegistryAccess;Ljava/util/List;)Lnet/minecraft/core/RegistryAccess$Frozen;",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;isEmpty()Z"),
            require = 1)
    private static boolean modularshoot$filterFrameworkLoadErrors(
            Map<ResourceKey<?>, Exception> errors) {
        DatapackLoadErrors.filter(errors);
        if (!errors.isEmpty()) {
            // Vanilla will log and throw for another registry; this reload
            // aborts and the listener never drains the captured errors.
            DatapackLoadErrors.clear();
        }
        return errors.isEmpty();
    }
}
