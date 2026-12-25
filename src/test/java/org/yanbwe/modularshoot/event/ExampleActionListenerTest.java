package org.yanbwe.modularshoot.event;

import java.util.List;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.component.PluginInstance;
import org.yanbwe.modularshoot.support.LangFiles;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shipped example action listener answers the action key for example guns
 * (the {@code modularshoot} namespace) with an action-bar line naming the gun
 * and its installed plugin count, and stays silent for everything else.
 */
class ExampleActionListenerTest {

    @Test
    void exampleGunGetsActionBarFeedbackWithNameAndPluginCount() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation gunId = ResourceLocation.fromNamespaceAndPath("modularshoot", "wp06_example_action_gun");
        TestGun.create(gunId, TestGun.defaultDefinition()).register(access);
        Player player = TestPlayer.create(access);
        ItemStack gun = TestGun.create(gunId).stack();

        Component feedback = ExampleActionListener.feedbackFor(player, gun);
        assertNotNull(feedback, "an example gun must respond to the action key");
        TranslatableContents contents = assertInstanceOf(TranslatableContents.class, feedback.getContents());
        assertEquals(ExampleActionListener.ACTION_FEEDBACK_KEY, contents.getKey());
        assertEquals("modularshoot.example.action.feedback", contents.getKey());
        assertEquals(2, contents.getArgs().length);
        assertEquals(gun.getHoverName().getString(), ((Component) contents.getArgs()[0]).getString());
        assertEquals(0, contents.getArgs()[1], "a fresh example gun has no installed plugins");

        GunData fresh = gun.get(ModularShootDataComponents.GUN_DATA.get());
        List<PluginInstance> installed = List.of(
                PluginInstance.create(gunId, UUID.randomUUID(), ResourceLocation.fromNamespaceAndPath("modularshoot", "example_melee")),
                PluginInstance.create(gunId, UUID.randomUUID(), ResourceLocation.fromNamespaceAndPath("modularshoot", "example_support")));
        gun.set(ModularShootDataComponents.GUN_DATA.get(), new GunData(
                fresh.gunId(), fresh.gunInstanceUuid(), installed, fresh.modifierVersion(), fresh.state()));

        Component withPlugins = ExampleActionListener.feedbackFor(player, gun);
        assertNotNull(withPlugins);
        TranslatableContents installedContents = assertInstanceOf(TranslatableContents.class, withPlugins.getContents());
        assertEquals(2, installedContents.getArgs()[1], "the demo reports the installed plugin count");
    }

    @Test
    void otherGunsAndPlainItemsGetNoFeedback() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ResourceLocation foreignId = ResourceLocation.fromNamespaceAndPath("othermod", "wp06_foreign_gun");
        TestGun.create(foreignId, TestGun.defaultDefinition()).register(access);
        Player player = TestPlayer.create(access);

        assertNull(ExampleActionListener.feedbackFor(player, TestGun.create(foreignId).stack()),
                "guns from other namespaces are not example guns");
        assertNull(ExampleActionListener.feedbackFor(player, new ItemStack(Items.APPLE)));
        assertNull(ExampleActionListener.feedbackFor(player, ItemStack.EMPTY));
    }

    @Test
    void feedbackKeyExistsInBothLanguagesAndNamesTheGunAndCount() {
        for (var lang : java.util.List.of(LangFiles.zh(), LangFiles.en())) {
            String text = lang.get(ExampleActionListener.ACTION_FEEDBACK_KEY);
            assertNotNull(text, "missing " + ExampleActionListener.ACTION_FEEDBACK_KEY);
            assertTrue(text.contains("%s"), "the line names the gun: " + text);
            assertTrue(text.contains("%s"), "the line reports the plugin count: " + text);
        }
        assertTrue(LangFiles.zh().containsKey(OffhandRestrictionHandler.OFFHAND_RESTRICTED_KEY));
    }
}
