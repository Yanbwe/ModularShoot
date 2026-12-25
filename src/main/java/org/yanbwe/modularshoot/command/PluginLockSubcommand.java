package org.yanbwe.modularshoot.command;

import java.util.UUID;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.ModularShootAPI;

/**
 * {@code /modularshoot plugin lock <instance_uuid> <true|false>} subcommand:
 * locks or unlocks one installed plugin instance on the executor's main-hand
 * gun.
 *
 * <p>Locked plugins are skipped by non-forced uninstalls; the lock is stored
 * on the gun's plugin instance so it travels with the item. The instance uuid
 * is the one shown by {@code /modularshoot plugins}.</p>
 */
public final class PluginLockSubcommand {

    private PluginLockSubcommand() {
    }

    /**
     * Builds the {@code lock} node under {@code plugin}.
     *
     * @return a literal-argument builder for {@code lock}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("lock")
                .then(Commands.argument("instance_uuid", UuidArgument.uuid())
                        .then(Commands.argument("locked", BoolArgumentType.bool())
                                .executes(PluginLockSubcommand::execute)));
    }

    private static int execute(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        UUID instanceUuid = UuidArgument.getUuid(context, "instance_uuid");
        boolean locked = BoolArgumentType.getBool(context, "locked");
        ApiResult<Void> result = setLocked(player.getMainHandItem(), instanceUuid, locked, source.getLevel().registryAccess());
        if (result.isFailure()) {
            source.sendFailure(CommandFeedback.error(result.errorCode(), result.messageOrNull()));
            return 0;
        }
        Component message = Component.translatable(
                locked ? "modularshoot.command.lock.locked" : "modularshoot.command.lock.unlocked", instanceUuid.toString())
                .withStyle(ChatFormatting.GREEN);
        source.sendSuccess(() -> message, false);
        return 1;
    }

    /**
     * Applies a lock state through the public API. Locked and unlocked are
     * both idempotent: asking for the state a plugin already has succeeds.
     *
     * @param gun        the gun stack to modify in place
     * @param instanceUuid the installed plugin instance to change
     * @param locked     requested lock state
     * @param access     registry view used to refresh modifiers
     * @return the API result; failures carry a translatable message
     */
    static ApiResult<Void> setLocked(ItemStack gun, UUID instanceUuid, boolean locked, RegistryAccess access) {
        return ModularShootAPI.setPluginLocked(gun, instanceUuid, locked, access);
    }
}
