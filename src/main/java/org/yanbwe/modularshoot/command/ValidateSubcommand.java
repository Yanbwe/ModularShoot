package org.yanbwe.modularshoot.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import org.yanbwe.modularshoot.datapack.DatapackLoadSummary;
import org.yanbwe.modularshoot.datapack.DatapackValidator;
import org.yanbwe.modularshoot.datapack.DiagnosticIssue;
import org.yanbwe.modularshoot.datapack.ValidationReport;

/**
 * {@code /modularshoot validate} subcommand: runs the read-only datapack
 * validator and reports per-registry load summaries plus every diagnostic
 * with its registry, entry id, JSON field path and stable code.
 *
 * <p>The command never throws on broken datapack data: decoding failures,
 * unknown fields, invalid modifier attributes, superseded duplicates and
 * dangling references are all rendered as report lines.</p>
 *
 * <p>Summaries are measured by a fresh read-only scan of the current resource
 * files, while cross-reference checks read the live reloadable registry
 * holder. NeoForge 21.1.233 does not rerun modded datapack registries on
 * {@code /reload}: the holder keeps the startup entries until the next world
 * load. After a file-only reload the scanned counts can therefore be higher
 * than the live holder entries; new entries become usable on the next load.</p>
 */
public final class ValidateSubcommand {

    private ValidateSubcommand() {
    }

    /**
     * Builds the {@code validate} subcommand node for registration by
     * {@link ModularShootCommand}.
     *
     * @return a literal-argument builder for {@code validate}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("validate").executes(ValidateSubcommand::execute);
    }

    private static int execute(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        try {
            MinecraftServer server = source.getServer();
            // Cross-reference checks read the live reloadable holder rather
            // than the server-wide composite access. On this NeoForge version
            // /reload only refreshes resources and listeners, so the holder
            // stays at the startup view; raw file counts may exceed it.
            ValidationReport report = DatapackValidator.validate(
                    server.getResourceManager(), server.reloadableRegistries().get());
            source.sendSuccess(() -> renderReport(report), false);
            return 1;
        } catch (RuntimeException e) {
            String message = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            source.sendFailure(Component.translatable("modularshoot.command.validate.failed", message)
                    .withStyle(ChatFormatting.RED));
            return 0;
        }
    }

    private static Component renderReport(ValidationReport report) {
        MutableComponent root = Component.empty()
                .append(Component.translatable("modularshoot.command.validate.header")
                        .withStyle(ChatFormatting.AQUA));
        String summaries = DatapackLoadSummary.formatAllSummaries(
                DatapackLoadSummary.fromReport(report));
        for (String line : summaries.split("\n")) {
            root.append(Component.literal("\n  " + line).withStyle(ChatFormatting.GRAY));
        }
        if (report.issues().isEmpty()) {
            int registries = report.sourceStats().size();
            int entries = report.sourceStats().values().stream()
                    .mapToInt(ValidationReport.SourceStats::attempted).sum();
            root.append(Component.literal("\n"))
                    .append(Component.translatable("modularshoot.command.validate.clean",
                            registries, entries).withStyle(ChatFormatting.GREEN));
            return root;
        }
        for (DiagnosticIssue issue : report.issues()) {
            ChatFormatting color = switch (issue.severity()) {
                case ERROR -> ChatFormatting.RED;
                case WARN -> ChatFormatting.YELLOW;
                case INFO -> ChatFormatting.GRAY;
            };
            root.append(Component.literal("\n  " + issue.format()).withStyle(color));
        }
        return root;
    }
}
