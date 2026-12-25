package org.yanbwe.modularshoot.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.yanbwe.modularshoot.ModularShoot;

/**
 * Registers the {@code /modularshoot} debug command tree on the NeoForge
 * game event bus.
 *
 * <p>The root node is gated behind op permission level {@code 2}, which
 * corresponds to the conceptual {@code modularshoot.command} permission node.
 * The read-only {@code stats} / {@code plugins} /
 * {@code variants} subcommands and the mutating {@code gun} / {@code plugin}
 * / {@code bullets} / {@code debug} subcommands and the read-only
 * {@code validate} diagnostics command are all wired in
 * {@link #buildRoot()}.</p>
 *
 * <p>Running {@code /modularshoot} with no argument, or
 * {@code /modularshoot help}, prints the help text listing every
 * subcommand. {@code list guns} / {@code list plugins} enumerate registered
 * definitions; {@code plugin uninstall ...} and {@code plugin lock ...} are
 * nested under {@code plugin}.</p>
 *
 * @see StatsSubcommand
 * @see PluginsSubcommand
 * @see GunSubcommand
 * @see PluginSubcommand
 * @see BulletsSubcommand
 * @see DebugSubcommand
 * @see VariantsSubcommand
 * @see ValidateSubcommand
 */
@EventBusSubscriber(modid = ModularShoot.MODID)
public final class ModularShootCommand {

    /** Op permission level required to run any {@code /modularshoot} subcommand. */
    private static final int PERMISSION_LEVEL = 2;

    private ModularShootCommand() {
    }

    /**
     * Fired on the NeoForge game bus whenever the command dispatcher is rebuilt.
     *
     * @param event the register-commands event carrying the dispatcher
     */
    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(buildRoot());
    }

    /**
     * Builds the {@code /modularshoot} root node with op gating and all
     * registered subcommands.
     */
    static LiteralArgumentBuilder<CommandSourceStack> buildRoot() {
        return Commands.literal("modularshoot")
                .requires(source -> source.hasPermission(PERMISSION_LEVEL))
                .executes(ModularShootCommand::showHelp)
                .then(Commands.literal("help").executes(ModularShootCommand::showHelp))
                .then(StatsSubcommand.create())
                .then(PluginsSubcommand.create())
                .then(GunSubcommand.create())
                .then(PluginSubcommand.create())
                .then(BulletsSubcommand.create())
                .then(DebugSubcommand.create())
                .then(VariantsSubcommand.create())
                .then(ListSubcommand.create())
                .then(ValidateSubcommand.create());
    }

    /** Sends the command overview (root with no argument, or {@code help}). */
    static int showHelp(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        MutableComponent help = Component.empty()
                .append(Component.translatable("modularshoot.command.help.header")
                        .withStyle(ChatFormatting.AQUA))
                .append(Component.literal("\n  "))
                .append(Component.translatable("modularshoot.command.help.usage")
                        .withStyle(ChatFormatting.GRAY))
                .append(Component.literal("\n  "))
                .append(Component.translatable("modularshoot.command.help.subcommands")
                        .withStyle(ChatFormatting.GRAY));
        source.sendSuccess(() -> help, false);
        return 1;
    }
}
