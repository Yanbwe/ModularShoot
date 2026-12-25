package org.yanbwe.modularshoot.command;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.attribute.AttributeModifierService;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;

/**
 * {@code /modularshoot gun <命名空间:枪械ID>} subcommand: gives the executor
 * a gun item stack bound to the specified gun definition.
 *
 * <p>The gun definition id is validated against the
 * {@code modularshoot:guns} dynamic registry of the executor's current world.
 * When the id does not exist a red failure notice is sent and the command
 * exits cleanly without crashing. When the id exists a fresh gun stack
 * (with a random instance uuid) is created via
 * {@link GunRegistry#createGunStack(ResourceLocation)} and added to the
 * executor's inventory; any overflow is dropped at the player's feet.
 * The {@code gun_id} argument completes registered gun ids as the player
 * types.</p>
 */
public final class GunSubcommand {

    private GunSubcommand() {
    }

    /**
     * Builds the {@code gun} subcommand node for registration by
     * {@link ModularShootCommand}.
     *
     * @return a literal-argument builder for {@code gun} with a
     *         {@code gun_id} resource-location argument
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("gun")
                .then(Commands.argument("gun_id", ResourceLocationArgument.id())
                        .suggests(CommandFeedback::suggestGunIds)
                        .executes(GunSubcommand::execute));
    }

    private static int execute(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        ServerPlayer player = source.getPlayerOrException();
        ResourceLocation gunId = ResourceLocationArgument.getId(context, "gun_id");

        if (GunRegistry.getGun(source.getLevel(), gunId).isEmpty()) {
            source.sendFailure(Component.translatable("modularshoot.command.gun_not_found", gunId)
                    .withStyle(ChatFormatting.RED));
            return 0;
        }

        ItemStack stack = GunRegistry.createGunStack(gunId);
        // Apply attribute modifiers according to the gun's AttributeMount:
        // item-mounted guns get non-zero stats (fire_rate, hit_damage, etc.);
        // player-mounted guns get ATTRIBUTE_MODIFIERS set to EMPTY because the
        // declaring side owns mounting. Without the item-side component an
        // item-mounted gun's vanilla base (0) is used for every attribute,
        // which makes the gun unable to fire (FireRateController rejects
        // fire_rate <= 0). Callers needing item-side modifiers should query
        // ModularShootAPI.getAttributeMount first.
        AttributeModifierService.refreshModifiers(stack, source.getLevel().registryAccess());
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
        source.sendSuccess(() -> Component.translatable("modularshoot.command.gun_given", gunId)
                .withStyle(ChatFormatting.GREEN), false);
        return 1;
    }
}
