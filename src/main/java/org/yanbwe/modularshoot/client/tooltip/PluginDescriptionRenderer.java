package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import org.yanbwe.modularshoot.plugin.PluginDefinition;

/**
 * Builds the description paragraph of a plugin from one shared implementation,
 * so the plugin item tooltip (before installation) and the gun's plugin bar
 * (after installation) always show the same text with the same styling.
 *
 * <p>Rules:</p>
 * <ul>
 *   <li>A short description (one paragraph of at most
 *       {@value #SHORT_DESCRIPTION_MAX_CODE_POINTS} code points) is always
 *       shown in full, without any Shift hint.</li>
 *   <li>A long description (several paragraphs or longer than the short
 *       limit) is collapsed when Shift is not held: the first
 *       {@value #SUMMARY_MAX_CODE_POINTS} code points of the flattened text
 *       plus an ellipsis, followed by the "hold Shift for details" hint. With
 *       Shift held every paragraph is shown in full, followed by the "press
 *       Shift to collapse" hint.</li>
 *   <li>Description lines use grey italics, which keeps them visually distinct
 *       from the plain grey brief line.</li>
 * </ul>
 */
public final class PluginDescriptionRenderer {

    /** Longest single-paragraph description still rendered in full without collapsing. */
    static final int SHORT_DESCRIPTION_MAX_CODE_POINTS = 36;

    /** Number of code points kept in a collapsed summary before the ellipsis. */
    static final int SUMMARY_MAX_CODE_POINTS = 24;

    private static final String ELLIPSIS = "…";
    private static final String SUMMARY_SEPARATOR = " ";

    private PluginDescriptionRenderer() {
    }

    /**
     * Renders the description paragraphs of a plugin definition.
     *
     * @param definition the plugin definition whose {@code description} is rendered
     * @param expanded   whether the expanded layer (Shift held) is active
     * @return the rendered lines; empty when the plugin has no description
     */
    public static List<Component> render(PluginDefinition definition, boolean expanded) {
        return render(definition.description(), expanded);
    }

    /**
     * Renders a raw description value.
     *
     * @param description the raw description ({@code lang:<key>} or plain text);
     *                    may be empty
     * @param expanded    whether the expanded layer (Shift held) is active
     * @return the rendered lines; empty when there is no description text
     */
    public static List<Component> render(Optional<String> description, boolean expanded) {
        if (description == null || description.isEmpty()) {
            return List.of();
        }
        return render(description.get(), expanded);
    }

    /**
     * Renders a raw description value.
     *
     * @param rawDescription the raw description ({@code lang:<key>} or plain text)
     * @param expanded       whether the expanded layer (Shift held) is active
     * @return the rendered lines; empty when the resolved text is blank
     */
    public static List<Component> render(String rawDescription, boolean expanded) {
        if (rawDescription == null || rawDescription.isBlank()) {
            return List.of();
        }
        String resolved = TooltipUtils.resolveText(rawDescription).getString();
        List<String> paragraphs = paragraphs(resolved);
        if (paragraphs.isEmpty()) {
            return List.of();
        }
        boolean longDescription = isLong(paragraphs);
        List<Component> lines = new ArrayList<>(paragraphs.size() + 1);
        if (expanded) {
            for (String paragraph : paragraphs) {
                lines.add(descriptionLine(paragraph));
            }
            if (longDescription) {
                lines.add(hint("modularshoot.tooltip.hint_shift_collapse_details"));
            }
        } else if (longDescription) {
            lines.add(descriptionLine(summarize(paragraphs)));
            lines.add(hint("modularshoot.tooltip.hint_shift_details"));
        } else {
            // 短描述（单段且不超过上限）在任何层都完整显示，也不需要 Shift 提示。
            lines.add(descriptionLine(paragraphs.get(0)));
        }
        return List.copyOf(lines);
    }

    /**
     * Reports whether a description counts as long and therefore collapses.
     *
     * @param rawDescription the raw description ({@code lang:<key>} or plain text)
     * @return {@code true} when the resolved description has several paragraphs
     *         or exceeds the short-description limit
     */
    static boolean isLongDescription(String rawDescription) {
        if (rawDescription == null || rawDescription.isBlank()) {
            return false;
        }
        String resolved = TooltipUtils.resolveText(rawDescription).getString();
        List<String> paragraphs = paragraphs(resolved);
        return !paragraphs.isEmpty() && isLong(paragraphs);
    }

    /**
     * Splits resolved text into trimmed, non-blank paragraphs.
     *
     * @param resolved the resolved description text
     * @return the paragraphs in source order
     */
    static List<String> paragraphs(String resolved) {
        List<String> paragraphs = new ArrayList<>();
        for (String line : resolved.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.isEmpty()) {
                paragraphs.add(trimmed);
            }
        }
        return paragraphs;
    }

    private static boolean isLong(List<String> paragraphs) {
        return paragraphs.size() > 1
                || codePointCount(paragraphs.get(0)) > SHORT_DESCRIPTION_MAX_CODE_POINTS;
    }

    private static String summarize(List<String> paragraphs) {
        String flat = String.join(SUMMARY_SEPARATOR, paragraphs);
        if (codePointCount(flat) <= SUMMARY_MAX_CODE_POINTS) {
            return flat;
        }
        int end = flat.offsetByCodePoints(0, SUMMARY_MAX_CODE_POINTS);
        return flat.substring(0, end).stripTrailing() + ELLIPSIS;
    }

    private static int codePointCount(String text) {
        return text.codePointCount(0, text.length());
    }

    private static Component descriptionLine(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY, ChatFormatting.ITALIC);
    }

    private static Component hint(String translationKey) {
        return Component.translatable(translationKey).withStyle(ChatFormatting.DARK_GRAY);
    }
}
