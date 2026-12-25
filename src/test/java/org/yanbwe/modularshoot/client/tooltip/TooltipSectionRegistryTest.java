package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Component;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeAll;
import org.yanbwe.modularshoot.api.TooltipAnchor;
import org.yanbwe.modularshoot.api.TooltipSection;
import org.yanbwe.modularshoot.api.TooltipSectionContext;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.*;

class TooltipSectionRegistryTest {
    private static TooltipSectionContext context;

    @BeforeAll
    static void bootstrapMinecraftRegistries() {
        TestRegistryAccess.create();
        context = new TooltipSectionContext(ItemStack.EMPTY, null, null, false);
    }

    private static TooltipSection section(String path, TooltipAnchor anchor, int order,
            java.util.function.Supplier<List<Component>> body) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("modularshoot_test", path);
        return new TooltipSection() {
            @Override public ResourceLocation id() { return id; }
            @Override public TooltipAnchor anchor() { return anchor; }
            @Override public int order() { return order; }
            @Override public List<Component> render(TooltipSectionContext context) { return body.get(); }
        };
    }

    @Test
    void rendersByAnchorThenOrderThenIdAndUnregisters() {
        List<Component> seen = new ArrayList<>();
        RegistrationHandle late = TooltipSectionRegistry.register(section("z", TooltipAnchor.PLUGINS, 10,
                () -> { seen.add(Component.literal("late")); return List.of(Component.literal("late")); }));
        RegistrationHandle early = TooltipSectionRegistry.register(section("a", TooltipAnchor.PLUGINS, 5,
                () -> { seen.add(Component.literal("early")); return List.of(Component.literal("early")); }));
        RegistrationHandle header = TooltipSectionRegistry.register(section("h", TooltipAnchor.HEADER, 99,
                () -> { seen.add(Component.literal("header")); return List.of(Component.literal("header")); }));
        try {
            List<Component> plugins = TooltipSectionRegistry.render(TooltipAnchor.PLUGINS, context);
            assertEquals(List.of(Component.literal("early"), Component.literal("late")), plugins);
            assertEquals(List.of(Component.literal("header")),
                    TooltipSectionRegistry.render(TooltipAnchor.HEADER, context));
            assertThrows(UnsupportedOperationException.class,
                    () -> TooltipSectionRegistry.sections().clear());
        } finally {
            header.unregister();
            early.unregister();
            late.unregister();
        }
        assertTrue(TooltipSectionRegistry.render(TooltipAnchor.PLUGINS, context).isEmpty());
    }

    @Test
    void throwingSectionIsIsolatedAndDoesNotStopOthers() {
        AtomicInteger calls = new AtomicInteger();
        RegistrationHandle bad = TooltipSectionRegistry.register(section("bad", TooltipAnchor.FOOTER, 0, () -> {
            calls.incrementAndGet();
            throw new IllegalStateException("deliberate test failure");
        }));
        RegistrationHandle good = TooltipSectionRegistry.register(section("good", TooltipAnchor.FOOTER, 1,
                () -> List.of(Component.literal("still here"))));
        try {
            List<Component> lines = TooltipSectionRegistry.render(TooltipAnchor.FOOTER, context);
            assertEquals(List.of(Component.literal("still here")), lines);
            assertEquals(1, calls.get());
        } finally {
            bad.unregister();
            good.unregister();
        }
    }

    @Test
    void unregisterIsIdempotentAndDoesNotRemoveReplacement() {
        RegistrationHandle first = TooltipSectionRegistry.register(section("dup", TooltipAnchor.SUMMARY, 0,
                () -> List.of(Component.literal("first"))));
        RegistrationHandle second = TooltipSectionRegistry.register(section("dup", TooltipAnchor.SUMMARY, 0,
                () -> List.of(Component.literal("second"))));
        first.unregister();
        assertEquals(List.of(Component.literal("second")),
                TooltipSectionRegistry.render(TooltipAnchor.SUMMARY, context));
        second.unregister();
        second.unregister();
        assertTrue(TooltipSectionRegistry.render(TooltipAnchor.SUMMARY, context).isEmpty());
    }

    @Test
    void nullLinesFromASectionAreSkipped() {
        List<Component> withNulls = new ArrayList<>();
        withNulls.add(Component.literal("first"));
        withNulls.add(null);
        withNulls.add(Component.literal("second"));
        RegistrationHandle handle = TooltipSectionRegistry.register(section("nulls", TooltipAnchor.ATTRIBUTES, 0,
                () -> withNulls));
        try {
            assertEquals(List.of(Component.literal("first"), Component.literal("second")),
                    TooltipSectionRegistry.render(TooltipAnchor.ATTRIBUTES, context));
        } finally {
            handle.unregister();
        }
    }

    @Test
    void contextIsPassedThroughUnchangedAndOnlyTheMatchingAnchorIsInvoked() {
        TooltipSectionContext advanced = new TooltipSectionContext(ItemStack.EMPTY, null, null, true);
        List<TooltipSectionContext> seen = new ArrayList<>();
        RegistrationHandle handle = TooltipSectionRegistry.register(new TooltipSection() {
            @Override public ResourceLocation id() { return ResourceLocation.fromNamespaceAndPath("modularshoot_test", "ctx"); }
            @Override public TooltipAnchor anchor() { return TooltipAnchor.SUMMARY; }
            @Override public int order() { return 0; }
            @Override public List<Component> render(TooltipSectionContext context) {
                seen.add(context);
                return List.of(Component.literal("advanced=" + context.advanced()));
            }
        });
        try {
            assertTrue(TooltipSectionRegistry.render(TooltipAnchor.ATTRIBUTES, advanced).isEmpty());
            assertTrue(seen.isEmpty(), "a section is only invoked for its own anchor");
            assertEquals(List.of(Component.literal("advanced=true")),
                    TooltipSectionRegistry.render(TooltipAnchor.SUMMARY, advanced));
            assertEquals(1, seen.size());
            assertSame(advanced, seen.get(0));
        } finally {
            handle.unregister();
        }
    }

    @Test
    void apiRegistrationHandleUnregistersTheSection() {
        RegistrationHandle handle = org.yanbwe.modularshoot.api.ModularShootAPI.registerTooltipSection(
                section("api", TooltipAnchor.FOOTER, 0, () -> List.of(Component.literal("via api"))));
        try {
            assertEquals(List.of(Component.literal("via api")), TooltipSectionRegistry.render(TooltipAnchor.FOOTER, context));
        } finally {
            handle.unregister();
        }
        assertTrue(TooltipSectionRegistry.render(TooltipAnchor.FOOTER, context).isEmpty());
    }
}
