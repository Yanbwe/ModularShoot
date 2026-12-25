package org.yanbwe.modularshoot.client.hit;

import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.LayeredDraw;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import org.yanbwe.modularshoot.ModularShoot;

/**
 * Draws the short-lived hit marker around the crosshair.
 *
 * <p>Four small diagonal ticks form an X just outside the vanilla crosshair.
 * The colour and fade come from {@link HitMarkerState}: white for an ordinary
 * entity hit, red for a kill, grey for a block hit. This is intentionally not
 * a full HUD — it draws nothing when no hit is active or when the player is
 * not in first person / has the HUD hidden / has a screen open.</p>
 *
 * <p>Registered by {@code ModularShootClientExtensions} via
 * {@link RegisterGuiLayersEvent#registerAbove} right above
 * {@link VanillaGuiLayers#CROSSHAIR} on the client mod bus.</p>
 */
public final class HitMarkerOverlay implements LayeredDraw.Layer {

    /** Resource id of the registered GUI layer. */
    public static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(ModularShoot.MODID, "hit_marker");

    /** The single layer instance registered on the client mod bus. */
    public static final HitMarkerOverlay INSTANCE = new HitMarkerOverlay();

    /** Gap in pixels between the crosshair centre and the start of each tick. */
    private static final int GAP = 5;

    /** Length of each diagonal tick in pixels. */
    private static final int ARM = 4;

    private HitMarkerOverlay() {
    }

    @Override
    public void render(GuiGraphics graphics, DeltaTracker deltaTracker) {
        int argb = HitMarkerState.shared().argb(System.nanoTime());
        if ((argb >>> 24) == 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || minecraft.screen != null
                || !minecraft.options.getCameraType().isFirstPerson()) {
            return;
        }
        int centerX = graphics.guiWidth() / 2;
        int centerY = graphics.guiHeight() / 2;
        for (int i = 0; i < ARM; i++) {
            int offset = GAP + i;
            // 左上、右上、左下、右下四条 1px 斜向短刻度。
            graphics.fill(centerX - offset - 1, centerY - offset - 1, centerX - offset, centerY - offset, argb);
            graphics.fill(centerX + offset, centerY - offset - 1, centerX + offset + 1, centerY - offset, argb);
            graphics.fill(centerX - offset - 1, centerY + offset, centerX - offset, centerY + offset + 1, argb);
            graphics.fill(centerX + offset, centerY + offset, centerX + offset + 1, centerY + offset + 1, argb);
        }
    }
}
