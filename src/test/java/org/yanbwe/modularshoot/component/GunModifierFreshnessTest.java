package org.yanbwe.modularshoot.component;

import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.DefinitionGeneration;
import org.yanbwe.modularshoot.support.TestGun;
import org.yanbwe.modularshoot.support.TestRegistryAccess;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WP-03 / R3: {@link GunData} revision + definition generation bookkeeping and
 * the generation-based {@link GunModifierFreshness} refresh rules.
 */
class GunModifierFreshnessTest {

    private static final ResourceLocation GUN_ID = ResourceLocation.fromNamespaceAndPath("modularshoot", "freshness_test_gun");

    private static GunData data(long revision, long generation, int modifierVersion) {
        return new GunData(GUN_ID, UUID.randomUUID(), List.of(), modifierVersion, new CompoundTag(), revision, generation);
    }

    @Test
    void createdGunDataHasPositiveRevisionAndGenerationZero() {
        GunData created = GunData.create(GUN_ID, UUID.randomUUID());
        assertTrue(created.revision() > 0, "a freshly created gun data gets a positive revision");
        assertEquals(0L, created.definitionGeneration());
    }

    @Test
    void stateMutationsBumpRevisionAndKeepGeneration() {
        GunData base = data(0L, 42L, 7);
        assertTrue(base.revision() > 0, "a non-positive explicit revision allocates a fresh one");

        GunData cleared = base.clearStateValue(ResourceLocation.fromNamespaceAndPath("modularshoot", "absent"));
        assertTrue(cleared.revision() > base.revision(), "clearStateValue allocates a strictly greater revision");
        assertEquals(42L, cleared.definitionGeneration(), "state edits keep the recorded generation");
        assertEquals(7, cleared.modifierVersion());

        GunData next = cleared.withStateMap(java.util.Map.of(), TestRegistryAccess.create());
        assertTrue(next.revision() > cleared.revision(), "withStateMap allocates a strictly greater revision");
        assertEquals(42L, next.definitionGeneration());
    }

    @Test
    void explicitRevisionIsKeptAndSequenceNeverGoesBackwards() {
        GunData high = data(1_000_000_000L, 0L, 0);
        assertEquals(1_000_000_000L, high.revision(), "an explicit positive revision is preserved");
        GunData later = data(0L, 0L, 0);
        assertTrue(later.revision() > 1_000_000_000L, "auto-allocated revisions continue above the highest seen");
    }

    @Test
    void codecRoundTripsRevisionAndGeneration() {
        GunData original = new GunData(GUN_ID, UUID.randomUUID(), List.of(), 3, new CompoundTag(), 123456L, 77L);
        var encoded = GunData.CODEC.encodeStart(JsonOps.INSTANCE, original);
        assertTrue(encoded.isSuccess(), "GunData encodes: " + encoded.error());
        var decoded = GunData.CODEC.parse(JsonOps.INSTANCE, encoded.getOrThrow());
        assertTrue(decoded.isSuccess(), "GunData decodes: " + decoded.error());
        GunData out = decoded.getOrThrow();
        assertEquals(original, out, "revision and definition generation survive a codec round trip");
        assertEquals(77L, out.definitionGeneration());
    }

    @Test
    void legacyJsonWithoutNewFieldsDecodesWithZeroGenerationAndFreshRevision() {
        GunData original = new GunData(GUN_ID, UUID.randomUUID(), List.of(), 0, new CompoundTag(), 1L, 77L);
        var encoded = GunData.CODEC.encodeStart(JsonOps.INSTANCE, original);
        assertTrue(encoded.isSuccess());
        com.google.gson.JsonObject legacy = encoded.getOrThrow().getAsJsonObject();
        legacy.remove("definition_generation");
        legacy.remove("revision");
        assertFalse(legacy.has("definition_generation"));
        assertFalse(legacy.has("revision"));

        var decoded = GunData.CODEC.parse(JsonOps.INSTANCE, legacy);
        assertTrue(decoded.isSuccess(), "legacy gun data still decodes: " + decoded.error());
        GunData out = decoded.getOrThrow();
        assertEquals(0L, out.definitionGeneration(), "missing definition_generation defaults to 0 (stale)");
        assertEquals(0, out.modifierVersion());
        assertTrue(out.revision() > 0, "missing revision is allocated fresh");
    }

    @Test
    void isFreshComparesRecordedGenerationWithCurrent() {
        long current = DefinitionGeneration.current();
        assertTrue(GunModifierFreshness.isFresh(data(0L, current, 0)));
        assertFalse(GunModifierFreshness.isFresh(data(0L, current - 1, 0)));
        long advanced = DefinitionGeneration.increment();
        assertFalse(GunModifierFreshness.isFresh(data(0L, current, 0)), "advancing the generation makes old data stale");
        assertTrue(GunModifierFreshness.isFresh(data(0L, advanced, 0)));
    }

    @Test
    void freshStackIsNotWrittenAtAll() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ItemStack stack = TestGun.create("fresh_no_write").stack();
        GunData before = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertNotNull(before);
        long current = DefinitionGeneration.current();
        stack.set(ModularShootDataComponents.GUN_DATA.get(),
                new GunData(before.gunId(), before.gunInstanceUuid(), before.installedPlugins(), 5, before.state(), before.revision(), current));
        GunData fresh = stack.get(ModularShootDataComponents.GUN_DATA.get());

        assertFalse(GunModifierFreshness.ensureGunModifiersFresh(stack, access), "a fresh stack needs no refresh");
        assertSame(fresh, stack.get(ModularShootDataComponents.GUN_DATA.get()), "no component write happened for a fresh stack");
        assertEquals(5, stack.get(ModularShootDataComponents.GUN_DATA.get()).modifierVersion());
    }

    @Test
    void stackWithoutGunDataIsLeftUntouched() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ItemStack plain = new ItemStack(Items.STICK);
        assertFalse(GunModifierFreshness.ensureGunModifiersFresh(plain, access));
        assertFalse(plain.has(ModularShootDataComponents.GUN_DATA.get()), "no gun data was attached to a non-gun stack");
    }

    @Test
    void serverRefreshBumpsModifierVersionGenerationAndRevision() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ItemStack stack = TestGun.create("server_refresh").stack();
        GunData before = stack.get(ModularShootDataComponents.GUN_DATA.get());
        long stale = DefinitionGeneration.current() - 1;
        GunData staleData = new GunData(before.gunId(), before.gunInstanceUuid(), before.installedPlugins(), 4, before.state(), before.revision(), stale);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), staleData);

        assertTrue(GunModifierFreshness.ensureGunModifiersFresh(stack, access), "a stale stack is refreshed");
        GunData after = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertEquals(5, after.modifierVersion(), "the server refresh increments modifierVersion so the client must resync");
        assertEquals(DefinitionGeneration.current(), after.definitionGeneration(), "the current generation is recorded");
        assertTrue(after.revision() > staleData.revision(), "the revision advances");
        assertEquals(staleData.gunId(), after.gunId());
        assertEquals(staleData.gunInstanceUuid(), after.gunInstanceUuid());

        assertFalse(GunModifierFreshness.ensureGunModifiersFresh(stack, access), "a second call is a no-op");
        assertSame(after, stack.get(ModularShootDataComponents.GUN_DATA.get()));
    }

    @Test
    void displayRefreshRecordsGenerationButKeepsModifierVersion() {
        TestRegistryAccess access = TestRegistryAccess.create();
        ItemStack stack = TestGun.create("display_refresh").stack();
        GunData before = stack.get(ModularShootDataComponents.GUN_DATA.get());
        GunData staleData = new GunData(before.gunId(), before.gunInstanceUuid(), before.installedPlugins(), 4, before.state(), before.revision(), DefinitionGeneration.current() - 1);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), staleData);

        assertTrue(GunModifierFreshness.ensureGunModifiersFreshForDisplay(stack, access), "a stale display copy is refreshed");
        GunData after = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertEquals(4, after.modifierVersion(), "the tooltip refresh never bumps the anti-cheat modifier version");
        assertEquals(DefinitionGeneration.current(), after.definitionGeneration(), "the local copy records the generation");
        assertTrue(after.revision() > staleData.revision());
        assertFalse(GunModifierFreshness.ensureGunModifiersFreshForDisplay(stack, access), "fresh after the display refresh");
    }

    @Test
    void recordModifiersRefreshedStampsGenerationAndBumpsVersionOnce() {
        ItemStack stack = TestGun.create("stamp_refresh").stack();
        GunData before = stack.get(ModularShootDataComponents.GUN_DATA.get());
        GunData staleData = new GunData(before.gunId(), before.gunInstanceUuid(), before.installedPlugins(), 4, before.state(), before.revision(), DefinitionGeneration.current() - 1);
        stack.set(ModularShootDataComponents.GUN_DATA.get(), staleData);

        assertTrue(GunModifierFreshness.recordModifiersRefreshed(stack), "a stale generation is stamped");
        GunData after = stack.get(ModularShootDataComponents.GUN_DATA.get());
        assertEquals(DefinitionGeneration.current(), after.definitionGeneration());
        assertEquals(5, after.modifierVersion(), "the stamp bumps modifierVersion so the client resyncs");
        assertTrue(after.revision() > staleData.revision());

        assertFalse(GunModifierFreshness.recordModifiersRefreshed(stack), "a second stamp is a no-op");
        assertSame(after, stack.get(ModularShootDataComponents.GUN_DATA.get()));
        assertFalse(GunModifierFreshness.recordModifiersRefreshed(new ItemStack(Items.STICK)), "non-gun stacks are ignored");
    }

    @Test
    void gunDataCompatConstructorsDefaultGenerationToZero() {
        GunData five = new GunData(GUN_ID, UUID.randomUUID(), List.of(), 0, new CompoundTag());
        assertEquals(0L, five.definitionGeneration());
        GunData six = new GunData(GUN_ID, UUID.randomUUID(), List.of(), 0, new CompoundTag(), 99L);
        assertEquals(0L, six.definitionGeneration());
        assertEquals(99L, six.revision());
        assertNotEquals(five.revision(), six.revision());
    }
}
