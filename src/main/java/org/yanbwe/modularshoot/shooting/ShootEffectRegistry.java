package org.yanbwe.modularshoot.shooting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.yanbwe.modularshoot.api.MutableBulletSnapshot;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;

/**
 * Registry and execution hub for {@link ShootEffect}s.
 *
 * <p>Provides the extension point where third-party mods register stackable
 * per-pellet effects. The framework itself registers zero effects
 * by default; probabilistic gameplay effects are intentionally left to other
 * mods.</p>
 *
 * <p>Effects receive the public {@link MutableBulletSnapshot} writable view of
 * the runtime's per-pellet copy. Their mutations compose in registration order
 * and become the frozen data of the registered bullet. The registry does not
 * expose the internal snapshot implementation to effects.</p>
 *
 * <p>The effect list is a {@link CopyOnWriteArrayList} so that registration
 * from mod init threads and iteration from the server shoot path do not
 * require external synchronisation. Registration happens rarely (during mod
 * init) while iteration happens on every pellet; the copy-on-write cost is
 * therefore paid on the rare path and iteration is lock-free.</p>
 *
 * <p>All methods are static; the class is not instantiable.</p>
 */
public final class ShootEffectRegistry {

    /**
     * Thread-safe list of effects registered by third-party mods.
     */
    private static final CopyOnWriteArrayList<ShootEffect> EFFECTS = new CopyOnWriteArrayList<>();

    private ShootEffectRegistry() {
    }

    /**
     * Registers a per-pellet shoot effect.
     *
     * <p>Registered effects are executed by {@link #applyEffects} on every
     * pellet, right after the pellet's snapshot copy and before spread
     * application. Effects run in registration order; later
     * effects see earlier mutations on the shared writable pellet view.</p>
     *
     * <p>Registration is idempotent: registering the same effect
     * instance again is a silent no-op, so hot-reloaded mod environments and
     * duplicated init paths cannot stack identical effects. Effects without a
     * custom {@code equals} are compared by identity.</p>
     *
     * <p>Safe to call during mod common-setup; the underlying list is
     * thread-safe.</p>
     *
     * @param effect the effect to register; must not be {@code null}
     */
    public static org.yanbwe.modularshoot.registry.RegistrationHandle register(ShootEffect effect) {
        Objects.requireNonNull(effect, "effect");
        EFFECTS.addIfAbsent(effect);
        return org.yanbwe.modularshoot.registry.RegistrationHandle.of("shoot_effects", null, () -> EFFECTS.remove(effect));
    }

    /**
     * Returns the registered effects.
     *
     * @return an immutable copy of the current effect list; never
     *         {@code null}, empty when no effects have been registered
     */
    public static List<ShootEffect> getEffects() {
        return Collections.unmodifiableList(new ArrayList<>(EFFECTS));
    }

    /**
     * 按注册顺序对一颗弹丸的可写快照执行全部效果。
     *
     * <p>Effects execute in registration order, each receiving the same
     * {@code pelletIndex}/{@code totalPellets} context and the same public
     * {@link MutableBulletSnapshot} view, so later effects observe the
     * mutations of earlier ones. The mutated pellet copy is later frozen into
     * the bullet's read-only snapshot. When no effects are registered this is
     * a no-op.</p>
     *
     * <p>Exception isolation: every effect runs through
     * {@link ExtensionInvoker}. An effect that throws is logged (first stack
     * trace per window, then an aggregated count) and skipped; the remaining
     * effects still run. {@link Error}s are never caught.</p>
     *
     * @param player       the shooting player; must not be {@code null}
     * @param gun          the gun item stack being fired; must not be {@code null}
     * @param snapshot     this pellet's writable API view; must not be {@code null}
     * @param pelletIndex  zero-based index of this pellet within the shot
     * @param totalPellets total number of pellets in this shot
     */
    public static void applyEffects(Player player, ItemStack gun, MutableBulletSnapshot snapshot,
                                    int pelletIndex, int totalPellets) {
        for (ShootEffect effect : EFFECTS) {
            ExtensionInvoker.run("shoot_effect:" + effect.getClass().getName(),
                    () -> effect.apply(player, gun, snapshot, pelletIndex, totalPellets));
        }
    }

    /**
     * Clears all registered effects (test isolation only; not part of the
     * public extension contract).
     */
    static void clear() {
        EFFECTS.clear();
    }
}
