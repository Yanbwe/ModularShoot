package org.yanbwe.modularshoot.client.tooltip;

import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.api.TooltipAnchor;
import org.yanbwe.modularshoot.api.TooltipSection;
import org.yanbwe.modularshoot.api.TooltipSectionContext;
import org.yanbwe.modularshoot.registry.ModularShootRegistries;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.registry.attribute.AttributeMeta;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestPlayer;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.yanbwe.modularshoot.client.tooltip.AttributeTooltipPlayerSideTest.plain;

/**
 * Regression tests for the aggregate tooltip cache ({@link TooltipBuilder}).
 *
 * <p>They drive the production cached path
 * ({@link TooltipBuilder#buildAggregatedTooltip}) for an ITEM-mounted gun with
 * a viewing player and prove that a warmed aggregate is invalidated when (a) a
 * modifier is added to, changed on or removed from a displayed player
 * attribute and (b) an extension section is registered, replaced or
 * unregistered. An unchanged state must still be served from the cache</p>
 */
class TooltipAggregateCacheInvalidationTest {

    static {
        // The aggregate builder consults StateTooltipBuilder, which needs the
        // NeoForge player-state attachment type bound; StateTooltipBuildTest
        // owns that headless bootstrap.
        try {
            Class.forName("org.yanbwe.modularshoot.client.tooltip.StateTooltipBuildTest");
        } catch (ClassNotFoundException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final ResourceLocation GUN_ID = ResourceLocation.parse("modularshoot:cache_invalidation_gun");
    private static final ResourceLocation HIT_DAMAGE = ResourceLocation.parse("modularshoot:hit_damage");
    private static final ResourceLocation ATTACK_DAMAGE = ResourceLocation.parse("minecraft:generic.attack_damage");
    private static final ResourceLocation SECTION_ID = ResourceLocation.parse("modularshoot_test:cache_invalidation_footer");

    private static Holder<Attribute> holder(ResourceLocation id) {
        return BuiltInRegistries.ATTRIBUTE.getHolder(id).orElseThrow();
    }

    private static AttributeModifier mod(String path, double amount) {
        return new AttributeModifier(ResourceLocation.fromNamespaceAndPath("modularshoot_test", path), amount,
                AttributeModifier.Operation.ADD_VALUE);
    }

    private static TestRegistryAccess access() {
        TestRegistryAccess access = TestRegistryAccess.create();
        access.register(ModularShootRegistries.ATTRIBUTE_META_KEY, HIT_DAMAGE, AttributeMeta.of(ATTACK_DAMAGE, 5.0));
        return access;
    }

    /** An ITEM-mounted gun: the mount that uses the aggregate cache with a viewing player. */
    private static ItemStack itemGun(TestRegistryAccess access) {
        return TestGun.create(GUN_ID, TestGun.definition(Map.of(HIT_DAMAGE, 7.0), Map.of(), Map.of()))
                .register(access).stack();
    }

    private static String joined(List<Component> lines) {
        StringBuilder sb = new StringBuilder();
        for (Component line : lines) {
            sb.append(plain(line)).append('\n');
        }
        return sb.toString();
    }

    private static TooltipSection footer(ResourceLocation id, String text) {
        return new TooltipSection() {
            @Override public ResourceLocation id() { return id; }
            @Override public TooltipAnchor anchor() { return TooltipAnchor.FOOTER; }
            @Override public int order() { return 0; }
            @Override public List<Component> render(TooltipSectionContext context) {
                return List.of(Component.literal(text));
            }
        };
    }

    @Test
    void itemMountedGunWithViewingPlayerInvalidatesWhenAttributeModifiersChange() {
        TestRegistryAccess access = access();
        ItemStack stack = itemGun(access);
        Player player = TestPlayer.create(access);
        AttributeInstance attack = player.getAttribute(holder(ATTACK_DAMAGE));
        assertNotNull(attack, "test player must carry the vanilla attack damage attribute");
        attack.setBaseValue(2.0);
        attack.addTransientModifier(mod("potion", 4.0));

        List<Component> warmed = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertTrue(joined(warmed).contains("attack_damage>: 6"), joined(warmed));
        assertSame(warmed, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                "an unchanged ITEM gun with a viewing player is served from the aggregate cache");

        // Add a modifier: 2 + 4 + 10 = 16.
        attack.addTransientModifier(mod("bonus", 10.0));
        List<Component> added = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertTrue(joined(added).contains("attack_damage>: 16"), joined(added));
        assertFalse(joined(added).contains("attack_damage>: 6"), "the stale value must not survive the add");
        assertSame(added, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                "the value after the add is cached under a new key");

        // Change the same modifier: 2 + 4 + 20 = 26.
        attack.addOrUpdateTransientModifier(mod("bonus", 20.0));
        List<Component> modified = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertTrue(joined(modified).contains("attack_damage>: 26"), joined(modified));
        assertFalse(joined(modified).contains("attack_damage>: 16"), "the stale value must not survive the change");
        assertSame(modified, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                "the value after the change is cached under a new key");

        // Remove the modifier again: back to 2 + 4 = 6.
        attack.removeModifier(mod("bonus", 20.0).id());
        List<Component> removed = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertTrue(joined(removed).contains("attack_damage>: 6"), joined(removed));
        assertFalse(joined(removed).contains("attack_damage>: 26"), "the stale value must not survive the removal");
        assertSame(removed, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                "the value after the removal is cached under a new key");
    }

    @Test
    void registeringAndUnregisteringSectionInvalidatesWarmAggregateCache() {
        TestRegistryAccess access = access();
        ItemStack stack = itemGun(access);
        Player player = TestPlayer.create(access);

        List<Component> warm = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertSame(warm, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                "cache hit while the extension registry is unchanged");
        assertFalse(joined(warm).contains("EXT_SECTION"), "no extension line before registration");

        RegistrationHandle handle = TooltipSectionRegistry.register(footer(SECTION_ID, "EXT_SECTION_V1"));
        try {
            List<Component> withSection = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
            assertEquals("EXT_SECTION_V1", plain(withSection.get(withSection.size() - 1)),
                    "a FOOTER section registered after the cache was warmed appears at the footer");
            assertTrue(joined(withSection).contains("<modularshoot.tooltip.attribute_header>"), "built-in bars stay");
            assertSame(withSection, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT),
                    "the section-bearing result is cached under the new key");
        } finally {
            handle.unregister();
        }

        List<Component> afterUnregister = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertFalse(joined(afterUnregister).contains("EXT_SECTION"),
                "unregistering the section invalidates the warm aggregate");
        assertEquals(warm.size(), afterUnregister.size(), "built-in bars remain after the section is gone");
    }

    @Test
    void replacingSectionByIdInvalidatesWarmAggregateCache() {
        TestRegistryAccess access = access();
        ItemStack stack = itemGun(access);
        Player player = TestPlayer.create(access);

        RegistrationHandle first = TooltipSectionRegistry.register(footer(SECTION_ID, "EXT_SECTION_V1"));
        RegistrationHandle replacement = null;
        try {
            List<Component> v1 = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
            assertTrue(joined(v1).contains("EXT_SECTION_V1"), joined(v1));
            assertSame(v1, TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT));

            replacement = TooltipSectionRegistry.register(footer(SECTION_ID, "EXT_SECTION_V2"));
            List<Component> v2 = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
            assertTrue(joined(v2).contains("EXT_SECTION_V2"), "replacing a section by id invalidates the warm aggregate");
            assertFalse(joined(v2).contains("EXT_SECTION_V1"), "the replaced section's line is gone");
            assertEquals(1, TooltipSectionRegistry.sections().stream()
                    .filter(section -> section.id().equals(SECTION_ID)).count());
        } finally {
            if (replacement != null) {
                replacement.unregister();
            }
            first.unregister();
        }
        List<Component> afterUnregister = TooltipBuilder.buildAggregatedTooltip(stack, player, access, TooltipView.DEFAULT);
        assertFalse(joined(afterUnregister).contains("EXT_SECTION"),
                "unregistering the replacement invalidates the aggregate again");
    }
}
