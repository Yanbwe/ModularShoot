package org.yanbwe.modularshoot.command;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.api.UninstallItemResult;
import org.yanbwe.modularshoot.api.UninstallOutcome;

/**
 * {@code /modularshoot plugin uninstall ...} subcommand tree: removes
 * installed plugins from the executor's main-hand gun.
 *
 * <pre>
 * /modularshoot plugin uninstall &lt;instance_uuid&gt;   remove one instance by uuid
 * /modularshoot plugin uninstall random              remove one random eligible instance
 * /modularshoot plugin uninstall type &lt;type_id&gt;      remove every instance of one slot type
 * /modularshoot plugin uninstall all                 remove every eligible instance
 * </pre>
 *
 * <p>Every form goes through the public API with {@code force=false} and
 * {@code returnItems=true}: locked plugins are never removed, overflow
 * protection stays active, and removed plugins are returned to the player's
 * inventory (or dropped when it is full). Batch results are reported item by
 * item so a locked plugin never hides the ones that were removed.</p>
 */
public final class PluginUninstallSubcommand {

    private PluginUninstallSubcommand() {
    }

    /**
     * Builds the {@code uninstall} node under {@code plugin}.
     *
     * @return a literal-argument builder for {@code uninstall}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("uninstall")
                .then(Commands.literal("random").executes(PluginUninstallSubcommand::uninstallRandom))
                .then(Commands.literal("all").executes(PluginUninstallSubcommand::uninstallAll))
                .then(Commands.literal("type")
                        .then(Commands.argument("type_id", ResourceLocationArgument.id())
                                .suggests(CommandFeedback::suggestPluginTypeIds)
                                .executes(PluginUninstallSubcommand::uninstallByType)))
                .then(Commands.argument("instance_uuid", UuidArgument.uuid())
                        .executes(PluginUninstallSubcommand::uninstallByUuid));
    }

    // ---- Command entry points -------------------------------------------

    private static int uninstallByUuid(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        UUID instanceUuid = UuidArgument.getUuid(context, "instance_uuid");
        return reportSingle(source, uninstallByUuid(player.getMainHandItem(), player, instanceUuid));
    }

    private static int uninstallRandom(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        return reportSingle(source, uninstallRandom(player.getMainHandItem(), player));
    }

    private static int uninstallByType(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ResourceLocation typeId = ResourceLocationArgument.getId(context, "type_id");
        return reportBatch(source, uninstallByType(player.getMainHandItem(), player, typeId));
    }

    private static int uninstallAll(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        return reportBatch(source, uninstallAll(player.getMainHandItem(), player));
    }

    // ---- API calls (package-private so tests can drive them directly) ---

    static ApiResult<UninstallOutcome> uninstallByUuid(ItemStack gun, Player player, UUID instanceUuid) {
        return ModularShootAPI.uninstallPlugin(gun, instanceUuid, player, false, true);
    }

    static ApiResult<UninstallOutcome> uninstallRandom(ItemStack gun, Player player) {
        return ModularShootAPI.uninstallRandomPlugin(gun, player, false, true);
    }

    static ApiResult<List<UninstallItemResult>> uninstallByType(ItemStack gun, Player player, ResourceLocation typeId) {
        return ModularShootAPI.uninstallPluginsByType(gun, player, typeId, false, true);
    }

    static ApiResult<List<UninstallItemResult>> uninstallAll(ItemStack gun, Player player) {
        return ModularShootAPI.uninstallAllPlugins(gun, player, false, true);
    }

    // ---- Feedback --------------------------------------------------------

    private static int reportSingle(CommandSourceStack source, ApiResult<UninstallOutcome> result) {
        if (result.isFailure()) {
            source.sendFailure(CommandFeedback.error(result.errorCode(), result.messageOrNull()));
            return 0;
        }
        source.sendSuccess(() -> singleSuccess(result.orElseThrow().pluginId()), false);
        return 1;
    }

    private static int reportBatch(CommandSourceStack source, ApiResult<List<UninstallItemResult>> result) {
        if (result.isFailure()) {
            source.sendFailure(CommandFeedback.error(result.errorCode(), result.messageOrNull()));
            return 0;
        }
        List<UninstallItemResult> items = result.orElseThrow();
        Component report = batchReport(items);
        if (items.isEmpty()) {
            source.sendFailure(report);
            return 0;
        }
        boolean anyRemoved = items.stream().anyMatch(UninstallItemResult::success);
        if (anyRemoved) {
            source.sendSuccess(() -> report, false);
        } else {
            source.sendFailure(report);
        }
        return anyRemoved ? 1 : 0;
    }

    /** Builds the success line for a single removal. */
    static Component singleSuccess(ResourceLocation pluginId) {
        return Component.translatable("modularshoot.command.uninstall.success", pluginId.toString())
                .withStyle(ChatFormatting.GREEN);
    }

    /**
     * Builds the report for a batch uninstall: removed plugin ids are listed,
     * then every item that could not be removed with its own reason.
     *
     * @param items per-plugin results from the API
     * @return the complete report component
     */
    static Component batchReport(List<UninstallItemResult> items) {
        if (items.isEmpty()) {
            return Component.translatable("modularshoot.command.uninstall.nothing").withStyle(ChatFormatting.YELLOW);
        }
        List<String> removed = new ArrayList<>();
        List<Component> failures = new ArrayList<>();
        for (UninstallItemResult item : items) {
            if (item.success()) {
                removed.add(item.outcome().pluginId().toString());
            } else {
                failures.add(CommandFeedback.error(item.errorCode(), item.message()));
            }
        }
        if (failures.isEmpty()) {
            return Component.translatable("modularshoot.command.uninstall.batch_success",
                    removed.size(), String.join(", ", removed)).withStyle(ChatFormatting.GREEN);
        }
        MutableComponent root;
        if (removed.isEmpty()) {
            root = Component.translatable("modularshoot.command.uninstall.batch_failed", failures.size());
        } else {
            root = Component.translatable("modularshoot.command.uninstall.batch_partial",
                    removed.size(), String.join(", ", removed), failures.size());
        }
        root.withStyle(ChatFormatting.YELLOW);
        for (Component failure : failures) {
            root.append(Component.literal("\n  • ").withStyle(ChatFormatting.GRAY));
            root.append(failure);
        }
        return root;
    }
}
