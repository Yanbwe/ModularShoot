package org.yanbwe.modularshoot.plugin;

import java.util.Objects;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.ItemStackedOnOtherEvent;
import org.jetbrains.annotations.Nullable;
import org.yanbwe.modularshoot.api.ApiErrorCode;
import org.yanbwe.modularshoot.api.ApiResult;
import org.yanbwe.modularshoot.api.InstallOutcome;
import org.yanbwe.modularshoot.component.GunData;
import org.yanbwe.modularshoot.component.ModularShootDataComponents;
import org.yanbwe.modularshoot.registry.gun.GunRegistry;
import org.yanbwe.modularshoot.registry.gun.GunSounds;
import org.yanbwe.modularshoot.util.GunRecognition;

/**
 * Container-GUI right-click handler that triggers plugin installation,
 * following the Apotheosis gem-socketing pattern.
 *
 * <p>Registered manually via {@code NeoForge.EVENT_BUS.register(new PluginInstallEventHandler())}
 * in {@link org.yanbwe.modularshoot.ModularShoot}. Listens to
 * {@link net.neoforged.neoforge.event.ItemStackedOnOtherEvent}.</p>
 *
 * <p>Interaction routing (matching Apotheosis {@code AdventureEvents.stackedOnOther}):</p>
 * <ul>
 *   <li>Right-click + plugin-on-gun → validate, and on success write results
 *       via {@link Slot#set} / {@link SlotAccess#set}, cancel the event,
 *       and play a sound. On failure the event is cancelled too, which
 *       suppresses the vanilla swap so the plugin and gun stay in their
 *       original slots; the localized failure reason is shown in the action
 *       bar.</li>
 *   <li>All other cursor/slot combinations → ignored.</li>
 * </ul>
 *
 * <p>This handler does <strong>not</strong> discriminate between client and
 * server — the install logic runs identically on both sides, matching how
 * Apotheosis handles gem socketing. Because
 * {@link PluginInstallService#installPlugin} operates on <strong>copies</strong>
 * and the results are written via {@code slot.set()} / {@code access.set()},
 * container sync handles the rest.</p>
 *
 * <h2>Creative menu (Apotheosis pattern)</h2>
 * <p>Inside the creative inventory, {@code ItemStackedOnOtherEvent} fires only
 * on the client (the creative screen never sends container-click packets), so
 * the install runs on the client alone. It still persists because
 * {@link PluginInstallService#installPlugin} is deterministic (works on
 * copies, derives the instance uuid from the player's random source) and the
 * creative screen's {@code CreativeInventoryListener} re-syncs changed
 * inventory slots to the server via {@code ServerboundSetCreativeModeSlot},
 * which the server trusts for creative players. Consequences, matching the
 * vanilla screen's structure:</p>
 * <ul>
 *   <li>Installs work in the <b>inventory tab</b> (real inventory slots);
 *       the item-picker tab's {@code CONTAINER} slots are virtual templates
 *       that never reach {@code doClick}, so stacking there is untouched.</li>
 *   <li>Sound and rejection messages are shown locally on the client for
 *       creative-menu clicks, since the server never fires there. Real
 *       containers play a single audible effect.</li>
 *   <li>The consumed plugin lives on the creative cursor (client-side only);
 *       this is invisible to the server and harmless in creative mode,
 *       exactly like Apotheosis's gem socketing.</li>
 * </ul>
 *
 * <h2>Known limitations</h2>
 * <ul>
 *   <li><b>Sound feedback.</b> The install sound is read from the gun
 *       definition's {@code sounds.plugin_install} slot (data-driven); when the slot is unconfigured the install is silent. In
 *       real containers the sound is played only on the server side (and
 *       synced to the client) to avoid a doubled audible effect from the
 *       bilateral event firing; in the creative menu it is played locally on
 *       the client instead (see above). The random pitch draw is kept on both
 *       sides to preserve player-random alignment (see
 *       {@link PluginInstallService#deriveInstanceUuid}).
 *       Extension mods wanting a custom install sound can listen to
 *       {@code PostPluginInstallEvent} and play their own sound.</li>
 * </ul>
 *
 * <p><b>Layer note:</b> this class (common plugin) currently imports
 * {@code net.minecraft.client.Minecraft} and
 * {@code net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen}
 * (client) for the creative-menu detection in
 * {@link #isCreativeMenuClick(Player)}. Dedicated-server safety is preserved
 * because the server never resolves these client references: the callers
 * short-circuit on {@code player.level().isClientSide()} first, so the
 * lazy/short-circuit resolution never evaluates them server-side (as explained
 * above). The import remains a known layering limitation.</p>
 *
 * @see PluginInstallService
 */
public final class PluginInstallEventHandler {

    /** Translation key for the action-bar warning shown when installation fails. */
    public static final String INSTALL_FAILED_KEY = "modularshoot.install_failed";

    /** 枪械定义 sounds 中的插件安装音效槽位名。 */
    private static final String INSTALL_SOUND_SLOT = "plugin_install";

    public PluginInstallEventHandler() {
    }

    /**
     * Routes container right-click stacking into the plugin install pipeline.
     *
     * <p>Filter order:</p>
     * <ol>
     *   <li>right-click only ({@link ClickAction#SECONDARY});</li>
     *   <li>carried item is a binding-aware plugin (native
     *       {@code modularshoot:plugin} with {@code plugin_data}, or an item
     *       bound via the {@code modularshoot:plugin_items} binding table);</li>
     *   <li>slot item is a binding-aware gun (native {@code modularshoot:gun}
     *       or an item bound via the {@code modularshoot:gun_items} binding
     *       table);</li>
     *   <li>slot allows modification ({@link Slot#allowModification}).</li>
     * </ol>
     * <p>On success the modified gun copy is placed into the slot via
     * {@link Slot#set}, the consumed plugin copy is placed onto the cursor via
     * {@link SlotAccess#set}, the event is cancelled, and a sound plays.
     * In real containers the sound is played only on the server side (synced
     * to the client); inside the creative menu — where the event fires on the
     * client only — sound and rejection messages are played locally
     * (see class Javadoc).
     * On failure the event is cancelled as well so the vanilla item swap is
     * suppressed and both items stay in their original slots; the localized
     * rejection reason is shown in the action bar.</p>
     *
     * @param event the stacking event fired by the container menu
     */
    @SubscribeEvent
    public void onItemStackedOnOther(ItemStackedOnOtherEvent event) {
        Player player = event.getPlayer();

        // Pre-install guard chain (creative guard, click action, plugin stack,
        // gun stack, slot modification) — see shouldHandle.
        if (!shouldHandle(player, event)) {
            return;
        }

        Slot slot = event.getSlot();
        SlotAccess access = event.getCarriedSlotAccess();
        ItemStack carriedItem = event.getCarriedItem();
        ItemStack stackedOnItem = event.getStackedOnItem();

        // 附加已由 PluginInstallService 在服务端副本上完成（installPlugin 内部的
        // 服务端守卫 + 惰性附加），本 handler 不再预附加。

        // Attempt installation (operates on copies, never mutates originals).
        ApiResult<InstallOutcome> result = PluginInstallService.installPlugin(
                stackedOnItem, carriedItem, player, player.level().registryAccess());

        if (result.isSuccess()) {
            applyInstallResult(event, player, slot, access, stackedOnItem, result.orElseThrow());
        } else {
            rejectInstall(event, player, result);
        }
    }

    /**
     * Runs the pre-install guard chain for a stacking event.
     *
     * <p>Filter order (matching the Javadoc of
     * {@link #onItemStackedOnOther}): right-click only, carried item is a
     * binding-aware plugin, slot item is a binding-aware gun, slot allows
     * modification.</p>
     *
     * @param player the player involved in the stacking event
     * @param event  the stacking event fired by the container menu
     * @return {@code true} when the event should proceed to installation,
     *         {@code false} when it should be ignored
     */
    private static boolean shouldHandle(Player player, ItemStackedOnOtherEvent event) {
        // Only handle right-click.
        if (event.getClickAction() != ClickAction.SECONDARY) {
            return false;
        }
        // Carried item must be a binding-aware plugin.
        if (!isPluginStack(event.getCarriedItem(), player.registryAccess())) {
            return false;
        }
        // Slot item must be a binding-aware gun.
        if (!GunRecognition.isGun(event.getStackedOnItem(), player.registryAccess())) {
            return false;
        }
        // Slot must allow modification (Apotheosis guard).
        return event.getSlot().allowModification(player);
    }

    /**
     * Writes a successful install back into the container and cancels the
     * event.
     *
     * <p>The modified gun copy is placed into the slot via {@link Slot#set}
     * and the consumed plugin copy onto the cursor via {@link SlotAccess#set};
     * cancelling suppresses the vanilla item swap. The pitch is drawn
     * independently on each side (client and server random sources are
     * unrelated, so there is no alignment promise),
     * but the sound is only played on the server side (and synced to the
     * client) to avoid a doubled audible effect from the bilateral event
     * firing. The sound event itself is read from the gun definition's
     * {@code sounds.plugin_install} slot; unconfigured slots stay silent.</p>
     *
     * @param event         the stacking event to cancel
     * @param player        the player performing the install
     * @param slot          the slot holding the gun
     * @param access        the carried slot access for the plugin
     * @param stackedOnItem the gun stack (source of the install sound lookup)
     * @param result        the successful install result
     */
    private static void applyInstallResult(ItemStackedOnOtherEvent event, Player player,
            Slot slot, SlotAccess access, ItemStack stackedOnItem,
            InstallOutcome result) {
        slot.set(result.installedGun());
        access.set(result.consumedPlugin());
        event.setCanceled(true);
        float pitch = 1.5F + 0.35F * (1 - 2 * player.getRandom().nextFloat());
        // One sound per perceived event: server side (synced to the client) in
        // real containers, or locally on the client inside the creative menu
        // where the server never fires (see class Javadoc).
        if (!player.level().isClientSide() || isCreativeMenuClick(player)) {
            playInstallSound(player, stackedOnItem, pitch);
        }
    }

    /**
     * Cancels the event on failure, suppressing the vanilla item swap.
     *
     * <p>The plugin and gun stay in their original slots instead of
     * confusingly exchanging places. The localized rejection reason is shown
     * in the action bar — on the server side in real containers, or locally
     * on the client inside the creative menu where the server never fires
     * (see class Javadoc). The {@value #INSTALL_FAILED_KEY} lang value already
     * ends with a colon, so the error message is appended directly without an
     * extra ": " separator.</p>
     *
     * @param event  the stacking event to cancel
     * @param player the player to notify
     * @param result the failed install result
     */
    private static void rejectInstall(ItemStackedOnOtherEvent event, Player player,
            ApiResult<InstallOutcome> result) {
        event.setCanceled(true);
        if (!player.level().isClientSide() || isCreativeMenuClick(player)) {
            Component message = Component.translatable(INSTALL_FAILED_KEY)
                    .append(failureMessage(result.errorCode(), result.messageOrNull()));
            player.displayClientMessage(message, true);
        }
    }

    /**
     * Builds the player-facing reason for a failed install.
     *
     * <p>A specific detail from the pipeline (validator message, cancel
     * reason, or the slot-specific message chosen by
     * {@link PluginInstallService}) always wins. When the failure carries no
     * detail, the code is mapped to a plain-language fallback so the player
     * never sees a missing translation key or an internal term.</p>
     *
     * @param code   the failure code
     * @param detail the detailed message, or {@code null}
     * @return the message shown in the action bar
     */
    public static Component failureMessage(@Nullable ApiErrorCode code, @Nullable Component detail) {
        if (detail != null) {
            return detail;
        }
        return Component.translatable(fallbackKey(code));
    }

    /**
     * Maps a failure code to a self-contained translation key used when the
     * pipeline supplied no detail message. Codes whose messages need
     * arguments (such as exclusive-group conflicts) fall back to the generic
     * text instead.
     *
     * @param code the failure code, possibly {@code null}
     * @return the translation key
     */
    public static String fallbackKey(@Nullable ApiErrorCode code) {
        if (code == null) {
            return "modularshoot.install.error.generic";
        }
        return switch (code) {
            case NOT_A_PLUGIN -> "modularshoot.install.error.not_plugin";
            case NOT_A_GUN, MISSING_GUN_DATA -> "modularshoot.install.error.no_gun_data";
            case PLUGIN_NOT_FOUND -> "modularshoot.install.error.missing_definition";
            case NO_MATCHING_TYPE -> "modularshoot.install.error.no_matching_type";
            case SLOTS_FULL -> "modularshoot.install.error.slots_full";
            case ALREADY_INSTALLED -> "modularshoot.install.error.already_installed";
            case CANCELLED -> "modularshoot.install.error.blocked";
            case LOCKED -> "modularshoot.uninstall.error.locked";
            default -> "modularshoot.install.error.generic";
        };
    }

    /**
     * Detects a stacking click inside the creative inventory menu.
     *
     * <p>The creative screen fires {@link ItemStackedOnOtherEvent} only on the
     * client (its {@code doClick} path runs through
     * {@code player.inventoryMenu} with no server-side counterpart), so sound
     * and rejection feedback must be produced locally there. The client-only
     * screen check is never evaluated on the server: the callers short-circuit
     * on {@code player.level().isClientSide()} first, so the {@code Minecraft}
     * reference is never resolved server-side.</p>
     *
     * @param player the player involved in the stacking event
     * @return {@code true} when the click happened inside the creative
     *         inventory menu and the player is in creative mode
     */
    private static boolean isCreativeMenuClick(Player player) {
        if (!player.level().isClientSide() || !player.isCreative()) {
            return false;
        }
        return Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen;
    }

    /**
     * Checks whether a stack is a binding-aware plugin item: a native {@code modularshoot:plugin} carrying
     * {@link org.yanbwe.modularshoot.component.PluginData}, or an item whose
     * id is bound to a plugin via the {@code modularshoot:plugin_items}
     * binding table.
     *
     * @param stack  the stack to test
     * @param access the runtime registry view used for the binding channel
     * @return {@code true} when the stack is a plugin via either channel
     */
    private static boolean isPluginStack(ItemStack stack, RegistryAccess access) {
        return GunRecognition.resolvePluginId(stack, access).isPresent();
    }

    /**
     * 播放插件安装音效。
     *
     * <p>音效从枪械定义 {@code sounds} 的 {@value #INSTALL_SOUND_SLOT} 槽位读取；
     * 槽位未配置、枪械定义不存在或音效未注册时静音，不播放任何声音。真实容器内
     * 仅服务端调用（同步给客户端），保持"单次可闻效果"约定；创造菜单内由
     * 客户端本地调用（服务端在该场景从不触发事件）。扩展模组需要自定义安装音效
     * 可监听 {@code PostPluginInstallEvent}。</p>
     *
     * <p>枪械定义声明 {@code sound_range} 时按固定可闻半径播放（与
     * {@code ShootingEngine.playShootSound} 一致），缺省用音效事件自带 range。
     * 音效以玩家实体为声源播放（跟随玩家移动），高速移动时不会因离开固定坐标
     * 的播放点而迅速听不到。真实容器内走服务端广播（{@code null} 排除位，安装者
     * 也在可闻范围内）；创造菜单内事件仅在客户端触发，需把本地玩家作为排除位传入
     * 才能通过 {@code ClientLevel} 的本地播放守卫。</p>
     *
     * @param player 执行安装的玩家
     * @param gun    被安装插件的枪械 ItemStack
     * @param pitch  随机音调（由调用方计算；双端各自独立抽取、无对齐承诺，仅播放端抽取）
     */
    private static void playInstallSound(Player player, ItemStack gun, float pitch) {
        GunData data = gun.get(ModularShootDataComponents.GUN_DATA.get());
        if (data == null) {
            return;
        }
        GunRegistry.getGun(player.level().registryAccess(), data.gunId())
                .flatMap(def -> GunSounds.get(def, INSTALL_SOUND_SLOT)
                        .map(id -> BuiltInRegistries.SOUND_EVENT.get(id))
                        .filter(Objects::nonNull)
                        .map(soundEvent -> GunSounds.getRange(def)
                                .map(range -> SoundEvent.createFixedRangeEvent(
                                        soundEvent.getLocation(), range))
                                .orElse(soundEvent)))
                .ifPresent(sound -> {
                    if (player.level().isClientSide()) {
                        // 创造菜单：事件仅客户端触发，排除位传本地玩家以通过守卫。
                        player.level()
                                .playSound(player, player, sound, SoundSource.PLAYERS, 1.0F, pitch);
                    } else {
                        // 真实容器：服务端广播，排除位 null（含安装者在内全可闻）。
                        player.level()
                                .playSound(null, player, sound, SoundSource.PLAYERS, 1.0F, pitch);
                    }
                });
    }
}
