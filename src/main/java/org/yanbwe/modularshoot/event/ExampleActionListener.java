package org.yanbwe.modularshoot.event;

import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.ModularShoot;
import org.yanbwe.modularshoot.api.event.ActionEvent;
import org.yanbwe.modularshoot.plugin.PluginUninstallService;
import org.yanbwe.modularshoot.util.GunRecognition;

/**
 * Demo consumer of the action key ({@link ActionEvent}) for the shipped
 * example guns.
 *
 * <p>The framework itself only fires {@link ActionEvent}; it implements no
 * action logic. This listener is the working example referenced by the
 * quick-start guide: when the player presses the action key (default R) while
 * holding a gun whose id is in the {@code modularshoot} namespace — the three
 * example guns — a short action-bar line names the gun and how many plugins
 * are installed on it. It does not cancel the event and does not touch the
 * gun stack, so addons can still layer their own skills on top. Guns from
 * other namespaces get no feedback from this listener.</p>
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class ExampleActionListener {

    /** Translation key of the action-bar line: gun display name, installed plugin count. */
    public static final String ACTION_FEEDBACK_KEY = "modularshoot.example.action.feedback";

    private ExampleActionListener() {
    }

    /**
     * Shows the demo action-bar feedback for example guns.
     *
     * @param event the action event posted by the server when the action key is pressed
     */
    @SubscribeEvent
    public static void onAction(ActionEvent event) {
        Component feedback = feedbackFor(event.getPlayer(), event.getGun());
        if (feedback != null) {
            event.getPlayer().displayClientMessage(feedback, true);
        }
    }

    /**
     * Builds the demo feedback line, or {@code null} when the gun is not an
     * example gun (not in the {@code modularshoot} namespace).
     *
     * @param player the player who pressed the action key
     * @param gun    the main-hand gun stack carried by the event
     * @return the action-bar text, or {@code null} when this listener stays silent
     */
    @Nullable
    static Component feedbackFor(Player player, ItemStack gun) {
        Optional<ResourceLocation> gunId = GunRecognition.resolveGunId(gun, player.registryAccess());
        if (gunId.isEmpty() || !ModularShoot.MODID.equals(gunId.get().getNamespace())) {
            return null;
        }
        // The shipped listener is framework-internal code, so it reads the
        // installed list through the internal service instead of the facade.
        int installed = PluginUninstallService.getInstalledPlugins(gun).size();
        return Component.translatable(ACTION_FEEDBACK_KEY, gun.getHoverName(), installed);
    }
}
