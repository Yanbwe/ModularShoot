package org.yanbwe.modularshoot.client.tooltip;

/**
 * Immutable snapshot of the modifier keys that decide which tooltip layer is
 * rendered.
 *
 * <p>The default layer (all flags {@code false}) only shows the compact core:
 * non-default attribute values and the plugin install status. Holding Shift
 * expands the full details (all attributes, trait list, slot breakdown and
 * plugin descriptions); Ctrl still expands every attribute; Alt expands the
 * trait list with descriptions.</p>
 *
 * <p>Builders accept an explicit view so layer behaviour can be unit-tested
 * without a live Minecraft window; production callers use {@link #current()}.</p>
 *
 * @param shift whether Shift is held (expanded details)
 * @param ctrl  whether Ctrl is held (all attributes)
 * @param alt   whether Alt is held (traits with descriptions)
 */
public record TooltipView(boolean shift, boolean ctrl, boolean alt) {

    /** No modifier key held: the compact default layer. */
    public static final TooltipView DEFAULT = new TooltipView(false, false, false);

    /**
     * Reads the live modifier state through {@link ModifierKeys}, which is safe
     * when no game window exists (headless tests, main-menu population).
     *
     * @return the current view
     */
    public static TooltipView current() {
        return new TooltipView(ModifierKeys.shiftDown(), ModifierKeys.controlDown(), ModifierKeys.altDown());
    }

    /**
     * @return {@code true} when every attribute should be listed, i.e. either
     *         Shift (full details) or Ctrl (all attributes) is held
     */
    public boolean showsAllAttributes() {
        return shift || ctrl;
    }

    /**
     * @return {@code true} when the trait list is visible; the list is hidden
     *         in the default layer and shown by Shift (list only) or Alt
     *         (list with descriptions)
     */
    public boolean showsTraits() {
        return shift || alt;
    }

    /**
     * @param value new Shift state
     * @return a copy with the given Shift state
     */
    public TooltipView withShift(boolean value) {
        return new TooltipView(value, ctrl, alt);
    }

    /**
     * @param value new Ctrl state
     * @return a copy with the given Ctrl state
     */
    public TooltipView withCtrl(boolean value) {
        return new TooltipView(shift, value, alt);
    }

    /**
     * @param value new Alt state
     * @return a copy with the given Alt state
     */
    public TooltipView withAlt(boolean value) {
        return new TooltipView(shift, ctrl, value);
    }
}
