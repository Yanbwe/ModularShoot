package org.yanbwe.modularshoot.support;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/**
 * 无头测试用的原版物品分配器：每次调用返回一个互不相同的已注册原版物品，
 * 让绑定注册表按物品 id 隔离各用例，而不向全局 {@code minecraft:item} 注册表写入测试条目。
 * Gradle 对每个测试类新开 JVM（{@code forkEvery = 1}），因此序号按类重置。
 */
public final class TestItems {

    private static final List<Item> POOL = List.of(
            Items.STICK, Items.APPLE, Items.BREAD, Items.PAPER, Items.STRING,
            Items.FEATHER, Items.BONE, Items.BRICK, Items.CLAY_BALL, Items.COAL,
            Items.CHARCOAL, Items.DIAMOND, Items.EMERALD, Items.GOLD_INGOT, Items.IRON_INGOT,
            Items.COPPER_INGOT, Items.NETHERITE_INGOT, Items.GOLD_NUGGET, Items.IRON_NUGGET, Items.GOLDEN_APPLE,
            Items.ARROW, Items.LEATHER, Items.ROTTEN_FLESH, Items.SPIDER_EYE, Items.GUNPOWDER,
            Items.FLINT, Items.QUARTZ, Items.AMETHYST_SHARD, Items.REDSTONE, Items.GLOWSTONE_DUST,
            Items.SUGAR, Items.EGG, Items.SLIME_BALL, Items.MAGMA_CREAM, Items.BLAZE_ROD,
            Items.GHAST_TEAR, Items.PHANTOM_MEMBRANE, Items.NAUTILUS_SHELL, Items.HEART_OF_THE_SEA, Items.ECHO_SHARD,
            Items.RABBIT_FOOT, Items.RABBIT_HIDE, Items.RABBIT, Items.COD, Items.SALMON,
            Items.TROPICAL_FISH, Items.PUFFERFISH, Items.INK_SAC, Items.GLOW_INK_SAC, Items.TURTLE_HELMET,
            Items.SHULKER_SHELL, Items.POPPED_CHORUS_FRUIT, Items.CHORUS_FRUIT, Items.END_CRYSTAL, Items.END_ROD,
            Items.DRAGON_BREATH, Items.EXPERIENCE_BOTTLE, Items.FIRE_CHARGE, Items.SNOWBALL, Items.SPECTRAL_ARROW);

    private static final AtomicInteger NEXT = new AtomicInteger();

    private TestItems() {
    }

    /** 返回本测试类中尚未使用过的下一个原版物品。 */
    public static Item next() {
        int index = NEXT.getAndIncrement();
        if (index >= POOL.size()) {
            throw new IllegalStateException("TestItems 物品池已耗尽，请为新用例扩充池或显式清理绑定");
        }
        return POOL.get(index);
    }
}