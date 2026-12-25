package org.yanbwe.modularshoot.command;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ModularShootAPI;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.plugin.PluginDefinition;
import org.yanbwe.modularshoot.plugin.PluginRegistry;
import org.yanbwe.modularshoot.registry.gun.GunDefinition;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;

/**
 * {@code /modularshoot list guns} and {@code /modularshoot list plugins}:
 * list every registered gun or plugin definition with its display name.
 *
 * <p>Ids come from the live datapack registries of the command source's
 * level and are sorted so the output is stable. {@code list plugins} also
 * marks plugins installed on the executor's main-hand gun, including their
 * lock state; without a player (console) the list simply has no marks.</p>
 */
public final class ListSubcommand {

    private ListSubcommand() {
    }

    /**
     * One listed definition.
     *
     * @param id        registry id shown to the player
     * @param nameKey   translation key of the display name, or {@code null} when unnamed
     * @param installed whether the plugin is installed on the main-hand gun
     * @param locked    whether that installed instance is locked
     */
    public record Entry(ResourceLocation id, @Nullable String nameKey, boolean installed, boolean locked) {
    }

    /**
     * Builds the {@code list} node with its {@code guns} and {@code plugins} children.
     *
     * @return a literal-argument builder for {@code list}
     */
    public static LiteralArgumentBuilder<CommandSourceStack> create() {
        return Commands.literal("list")
                .then(Commands.literal("guns").executes(ListSubcommand::listGuns))
                .then(Commands.literal("plugins").executes(ListSubcommand::listPlugins));
    }

    private static int listGuns(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        RegistryAccess access = source.getLevel().registryAccess();
        List<Entry> guns = GunRegistry.getAllGunIds(access).stream()
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .map(id -> new Entry(id, GunRegistry.getGun(access, id).flatMap(GunDefinition::name).orElse(null), false, false))
                .toList();
        source.sendSuccess(() -> gunsComponent(guns), false);
        return guns.isEmpty() ? 0 : 1;
    }

    private static int listPlugins(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        RegistryAccess access = source.getLevel().registryAccess();
        Map<ResourceLocation, PluginInstance> installed = new HashMap<>();
        ServerPlayer player = source.getPlayer();
        if (player != null) {
            ItemStack gun = player.getMainHandItem();
            if (ModularShootAPI.isGun(gun, access)) {
                for (PluginInstance instance : ModularShootAPI.getInstalledPlugins(gun)) {
                    installed.putIfAbsent(instance.pluginId(), instance);
                }
            }
        }
        List<Entry> plugins = PluginRegistry.getAllPluginIds(access).stream()
                .sorted(Comparator.comparing(ResourceLocation::toString))
                .map(id -> {
                    PluginInstance instance = installed.get(id);
                    String nameKey = PluginRegistry.getPlugin(access, id).flatMap(PluginDefinition::name).orElse(null);
                    return new Entry(id, nameKey, instance != null, instance != null && instance.locked());
                })
                .toList();
        source.sendSuccess(() -> pluginsComponent(plugins), false);
        return plugins.isEmpty() ? 0 : 1;
    }

    /** Builds the gun listing: count header plus one line per gun. */
    static Component gunsComponent(List<Entry> guns) {
        if (guns.isEmpty()) {
            return Component.translatable("modularshoot.command.list.guns_empty").withStyle(ChatFormatting.YELLOW);
        }
        MutableComponent root = Component.translatable("modularshoot.command.list.guns_header", guns.size())
                .withStyle(ChatFormatting.AQUA);
        for (Entry gun : guns) {
            appendEntry(root, gun, false);
        }
        return root;
    }

    /** Builds the plugin listing: count header plus one line per plugin and install/lock marks. */
    static Component pluginsComponent(List<Entry> plugins) {
        if (plugins.isEmpty()) {
            return Component.translatable("modularshoot.command.list.plugins_empty").withStyle(ChatFormatting.YELLOW);
        }
        MutableComponent root = Component.translatable("modularshoot.command.list.plugins_header", plugins.size())
                .withStyle(ChatFormatting.AQUA);
        for (Entry plugin : plugins) {
            appendEntry(root, plugin, true);
        }
        return root;
    }

    private static void appendEntry(MutableComponent root, Entry entry, boolean showState) {
        root.append(Component.literal("\n  • ").withStyle(ChatFormatting.GRAY));
        root.append(Component.literal(entry.id().toString()).withStyle(ChatFormatting.WHITE));
        if (entry.nameKey() != null) {
            root.append(Component.literal(" — ").withStyle(ChatFormatting.DARK_GRAY));
            root.append(Component.translatable(entry.nameKey()).withStyle(ChatFormatting.GRAY));
        }
        if (!showState || !entry.installed()) {
            return;
        }
        root.append(Component.literal("  "));
        root.append(Component.translatable("modularshoot.command.list.mark_installed").withStyle(ChatFormatting.GREEN));
        if (entry.locked()) {
            root.append(Component.literal(" "));
            root.append(Component.translatable("modularshoot.command.list.mark_locked").withStyle(ChatFormatting.RED));
        }
    }
}

