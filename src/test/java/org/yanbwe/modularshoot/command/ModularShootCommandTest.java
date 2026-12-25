package org.yanbwe.modularshoot.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.UuidArgument;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks the shape of the {@code /modularshoot} command tree: the help and
 * list entries, the plugin lifecycle subcommands, and the tab-completion
 * providers attached to every id argument.
 */
class ModularShootCommandTest {

    @BeforeAll
    static void bootstrapRegistries() {
        // Building the root touches the stats command holder, which resolves
        // real game registries. Use the shared fixture so the mod list and
        // NeoForge runtime registries are prepared as in the other unit tests.
        TestRegistryAccess.create();
    }

    private static CommandNode<CommandSourceStack> root() {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        return dispatcher.register(ModularShootCommand.buildRoot());
    }

    private static Set<String> childNames(CommandNode<?> node) {
        Set<String> names = new TreeSet<>();
        for (CommandNode<?> child : node.getChildren()) {
            names.add(child.getName());
        }
        return names;
    }

    private static CommandNode<CommandSourceStack> child(CommandNode<CommandSourceStack> parent, String name) {
        CommandNode<CommandSourceStack> child = parent.getChild(name);
        assertNotNull(child, () -> "missing command node '" + name + "' under '" + parent.getName() + "'; have " + childNames(parent));
        return child;
    }

    @Test
    void rootExposesEveryDocumentedSubcommand() {
        CommandNode<CommandSourceStack> root = root();
        assertEquals("modularshoot", root.getName());
        assertEquals(Set.of("help", "stats", "plugins", "gun", "plugin", "bullets", "debug", "variants", "list", "validate"),
                childNames(root));
        assertNotNull(root.getCommand(), "bare /modularshoot prints the overview");
        assertNotNull(child(root, "help").getCommand(), "/modularshoot help prints the overview");
        assertNotNull(root.getRequirement(), "the root is op-gated");
    }

    @Test
    void listSubcommandEnumeratesGunsAndPlugins() {
        CommandNode<CommandSourceStack> list = child(root(), "list");
        assertEquals(Set.of("guns", "plugins"), childNames(list));
        assertNotNull(child(list, "guns").getCommand());
        assertNotNull(child(list, "plugins").getCommand());
    }

    @Test
    void pluginSubcommandOffersUninstallAndLock() {
        CommandNode<CommandSourceStack> plugin = child(root(), "plugin");
        assertEquals(Set.of("plugin_id", "uninstall", "lock"), childNames(plugin));
        ArgumentCommandNode<CommandSourceStack, ?> pluginId = assertInstanceOf(ArgumentCommandNode.class, child(plugin, "plugin_id"));
        assertInstanceOf(ResourceLocationArgument.class, pluginId.getType());
        assertNotNull(pluginId.getCustomSuggestions(), "plugin ids are tab-completed");
        assertNotNull(pluginId.getCommand());
        assertEquals(Set.of("count"), childNames(pluginId));
    }

    @Test
    void uninstallAcceptsUuidRandomTypeAndAll() {
        CommandNode<CommandSourceStack> uninstall = child(child(root(), "plugin"), "uninstall");
        assertEquals(Set.of("random", "all", "type", "instance_uuid"), childNames(uninstall));
        assertNotNull(child(uninstall, "random").getCommand());
        assertNotNull(child(uninstall, "all").getCommand());
        ArgumentCommandNode<CommandSourceStack, ?> uuid = assertInstanceOf(ArgumentCommandNode.class, child(uninstall, "instance_uuid"));
        assertInstanceOf(UuidArgument.class, uuid.getType());
        assertNotNull(uuid.getCommand());
        CommandNode<CommandSourceStack> type = child(uninstall, "type");
        assertEquals(Set.of("type_id"), childNames(type));
        ArgumentCommandNode<CommandSourceStack, ?> typeId = assertInstanceOf(ArgumentCommandNode.class, child(type, "type_id"));
        assertInstanceOf(ResourceLocationArgument.class, typeId.getType());
        assertNotNull(typeId.getCustomSuggestions(), "plugin type ids are tab-completed");
        assertNotNull(typeId.getCommand());
    }

    @Test
    void lockTakesAUuidAndABoolean() {
        CommandNode<CommandSourceStack> lock = child(child(root(), "plugin"), "lock");
        assertEquals(Set.of("instance_uuid"), childNames(lock));
        ArgumentCommandNode<CommandSourceStack, ?> uuid = assertInstanceOf(ArgumentCommandNode.class, child(lock, "instance_uuid"));
        assertInstanceOf(UuidArgument.class, uuid.getType());
        assertEquals(Set.of("locked"), childNames(uuid));
        ArgumentCommandNode<CommandSourceStack, ?> locked = assertInstanceOf(ArgumentCommandNode.class, child(uuid, "locked"));
        assertInstanceOf(BoolArgumentType.class, locked.getType());
        assertNotNull(locked.getCommand());
    }

    @Test
    void gunArgumentCompletesGunIds() {
        ArgumentCommandNode<CommandSourceStack, ?> gunId = assertInstanceOf(ArgumentCommandNode.class,
                child(child(root(), "gun"), "gun_id"));
        assertInstanceOf(ResourceLocationArgument.class, gunId.getType());
        assertNotNull(gunId.getCustomSuggestions(), "gun ids are tab-completed");
        assertTrue(gunId.getCommand() != null);
    }
}

