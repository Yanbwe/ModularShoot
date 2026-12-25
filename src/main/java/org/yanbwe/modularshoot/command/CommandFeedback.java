package org.yanbwe.modularshoot.command;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.plugin.PluginTypeRegistry;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;

/**
 * Shared feedback text and tab-completion helpers for the
 * {@code /modularshoot} command tree.
 *
 * <p>Failure text always comes from a translation key: the API's detailed
 * message is used when present, otherwise the error code is mapped to a
 * self-contained fallback. Completion lists are built from the live
 * datapack registries of the command source's level and filtered by the
 * already typed prefix.</p>
 */
public final class CommandFeedback {

    private CommandFeedback() {
    }

    /**
     * Returns the text shown for a failed command result.
     *
     * @param code   the failure code, possibly {@code null}
     * @param detail the detailed message returned by the API, possibly {@code null}
     * @return a translatable message; never {@code null}
     */
    public static Component error(@Nullable ApiErrorCode code, @Nullable Component detail) {
        return detail != null ? detail : Component.translatable(errorKey(code));
    }

    /**
     * Maps an error code to the translation key used when the API returned no
     * detail message.
     *
     * @param code the failure code, possibly {@code null}
     * @return the translation key
     */
    public static String errorKey(@Nullable ApiErrorCode code) {
        if (code == null) {
            return "modularshoot.command.error.generic";
        }
        return switch (code) {
            case NOT_A_GUN, MISSING_GUN_DATA -> "modularshoot.uninstall.error.not_gun_or_no_data";
            case INSTANCE_NOT_FOUND -> "modularshoot.uninstall.error.uuid_not_found";
            case LOCKED -> "modularshoot.uninstall.error.locked";
            case CANCELLED -> "modularshoot.uninstall.error.canceled";
            case WOULD_OVERFLOW -> "modularshoot.uninstall.error.would_overflow";
            case NO_CANDIDATE -> "modularshoot.uninstall.error.no_candidate";
            case INVALID_ARGUMENT -> "modularshoot.command.error.invalid_argument";
            case INTERNAL_ERROR -> "modularshoot.api.error.internal_error";
            default -> "modularshoot.command.error.generic";
        };
    }

    /**
     * Filters resource ids by the typed prefix and renders them as strings.
     *
     * @param ids       candidate ids
     * @param remaining text already typed by the player
     * @return matching ids in sorted order
     */
    public static List<String> filterIds(Collection<ResourceLocation> ids, String remaining) {
        String prefix = remaining == null ? "" : remaining.toLowerCase(Locale.ROOT);
        return ids.stream()
                .map(ResourceLocation::toString)
                .filter(id -> {
                    String lower = id.toLowerCase(Locale.ROOT);
                    int colon = lower.indexOf(':');
                    String path = colon >= 0 ? lower.substring(colon + 1) : lower;
                    // A bare prefix completes the path, while a namespaced
                    // prefix (or a partial namespace) matches the full id.
                    return lower.startsWith(prefix) || path.startsWith(prefix);
                })
                .sorted()
                .toList();
    }

    /** Suggests the ids of all registered gun definitions. */
    public static CompletableFuture<Suggestions> suggestGunIds(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return suggestIds(GunRegistry.getAllGunIds(context.getSource().getLevel().registryAccess()), builder);
    }

    /** Suggests the ids of all registered plugin definitions. */
    public static CompletableFuture<Suggestions> suggestPluginIds(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return suggestIds(PluginRegistry.getAllPluginIds(context.getSource().getLevel().registryAccess()), builder);
    }

    /** Suggests the ids of all registered plugin type definitions. */
    public static CompletableFuture<Suggestions> suggestPluginTypeIds(
            CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        return suggestIds(PluginTypeRegistry.getAllPluginTypeIds(context.getSource().getLevel().registryAccess()), builder);
    }

    private static CompletableFuture<Suggestions> suggestIds(Collection<ResourceLocation> ids, SuggestionsBuilder builder) {
        return SharedSuggestionProvider.suggest(filterIds(ids, builder.getRemaining()), builder);
    }
}
