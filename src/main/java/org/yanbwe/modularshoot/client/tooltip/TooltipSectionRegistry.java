package org.yanbwe.modularshoot.client.tooltip;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.api.TooltipAnchor;
import org.yanbwe.modularshoot.api.TooltipSection;
import org.yanbwe.modularshoot.api.TooltipSectionContext;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.registry.RegistrationHandle;

/**
 * Registry for public tooltip extension sections. Rendering is deterministic
 * (anchor, order, id) and each section is isolated from failures in others.
 *
 * <p>Every section callback runs through {@link ExtensionInvoker}, so a
 * throwing or misbehaving extension is logged with its section id and skipped
 * without affecting the built-in gun tooltip or any other section.</p>
 *
 * <p>The registry keeps a monotonic change counter that advances whenever a
 * section is registered, replaced or unregistered. The aggregate tooltip cache
 * folds {@link #changeVersion()} into its cache key, so a warmed tooltip never
 * keeps showing a removed section or misses a newly registered one.</p>
 */
public final class TooltipSectionRegistry {
    private static final Map<ResourceLocation, TooltipSection> SECTIONS = new ConcurrentHashMap<>();
    private static final AtomicLong CHANGE_VERSION = new AtomicLong();
    private static final Comparator<TooltipSection> ORDER = Comparator
            .comparingInt((TooltipSection s) -> s.anchor().ordinal())
            .thenComparingInt(TooltipSection::order)
            .thenComparing(s -> s.id().toString());

    private TooltipSectionRegistry() {
    }

    /**
     * Returns the registry's change counter. It advances on every effective
     * registration, replacement and unregistration, so callers can fold it
     * into a cache key to invalidate results built from an older section set.
     *
     * @return the current change counter
     */
    static long changeVersion() {
        return CHANGE_VERSION.get();
    }

    public static RegistrationHandle register(TooltipSection section) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(section.id(), "section.id");
        Objects.requireNonNull(section.anchor(), "section.anchor");
        SECTIONS.put(section.id(), section);
        CHANGE_VERSION.incrementAndGet();
        return RegistrationHandle.of("tooltip_sections", section.id(), () -> {
            // Only an effective removal changes the rendered section set; a
            // stale handle whose id was replaced or already removed must not
            // invalidate caches.
            if (SECTIONS.remove(section.id(), section)) {
                CHANGE_VERSION.incrementAndGet();
            }
        });
    }

    public static List<TooltipSection> sections() {
        List<TooltipSection> list = new ArrayList<>(SECTIONS.values());
        list.sort(ORDER);
        return List.copyOf(list);
    }

    public static List<Component> render(TooltipAnchor anchor, TooltipSectionContext context) {
        List<Component> lines = new ArrayList<>();
        for (TooltipSection section : sections()) {
            if (section.anchor() != anchor) {
                continue;
            }
            List<Component> rendered = ExtensionInvoker.invoke(
                    "tooltip_section:" + section.id(),
                    () -> section.render(context),
                    List.of());
            for (Component line : rendered) {
                if (line != null) {
                    lines.add(line);
                }
            }
        }
        return List.copyOf(lines);
    }
}
