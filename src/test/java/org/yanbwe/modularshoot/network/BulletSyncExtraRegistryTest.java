package org.yanbwe.modularshoot.network;

import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.yanbwe.modularshoot.registry.RegistrationHandle;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.bullet.BulletSnapshot;
import org.yanbwe.modularshoot.bullet.ComposedBulletStyle;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unit tests for the bullet sync extension channel (WP-03 / API-07):
 * {@link BulletSyncExtraRegistry} frames every provider's bytes as
 * {@code count × (id, length, bytes)} keyed by a stable
 * {@link ResourceLocation} provider id, and {@link BulletSyncExtraRegistry#split}
 * restores them by id. Unknown ids are skipped by their length prefix, faulty
 * providers are isolated and never crash sync.
 */
class BulletSyncExtraRegistryTest {

    private static final ResourceLocation ID_A = ResourceLocation.fromNamespaceAndPath("examplemod", "a");
    private static final ResourceLocation ID_B = ResourceLocation.fromNamespaceAndPath("examplemod", "b");
    private static final ResourceLocation ID_UNKNOWN = ResourceLocation.fromNamespaceAndPath("othermod", "unknown");

    @BeforeEach
    void clearRegistry() {
        BulletSyncExtraRegistry.clear();
        RateLimitedLogger.resetForTests();
    }

    /** Builds a minimal bullet (same recipe as BulletHookInvokerTest). */
    private static BulletRecord bullet() {
        return new BulletRecord(
                new BulletSnapshot(
                        new HashMap<>(), new HashMap<>(), null, null, null, null, new HashMap<>()),
                null, Vec3.ZERO, new Vec3(1, 0, 0), 1, ComposedBulletStyle.DEFAULT);
    }

    @Test
    void noProvidersCollectsEmptyPayload() {
        byte[] payload = BulletSyncExtraRegistry.collect(bullet());
        assertEquals(0, payload.length, "no providers must produce an empty payload");
        assertTrue(BulletSyncExtraRegistry.split(payload).isEmpty());
        assertTrue(BulletSyncExtraRegistry.split(null).isEmpty());
    }

    @Test
    void collectSplitRoundTripsEveryProviderById() {
        byte[] first = new byte[] {1, 2, 3};
        byte[] second = new byte[] {9, 8, 7, 6};
        RegistrationHandle handleA = BulletSyncExtraRegistry.register(ID_A, bullet -> first);
        RegistrationHandle handleB = BulletSyncExtraRegistry.register(ID_B, bullet -> second);
        assertTrue(handleA.isActive());
        assertTrue(handleB.isActive());

        byte[] payload = BulletSyncExtraRegistry.collect(bullet());
        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(payload);

        assertEquals(2, split.size());
        assertArrayEquals(first, split.get(ID_A));
        assertArrayEquals(second, split.get(ID_B));
    }

    @Test
    void duplicateIdIsRejected() {
        RegistrationHandle handle = BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1});
        assertThrows(IllegalArgumentException.class,
                () -> BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {2}),
                "a second registration for the same id must be rejected");
        assertTrue(handle.isActive());
        assertEquals(1, BulletSyncExtraRegistry.getProviders().size());
    }

    @Test
    void nullAndEmptyContributionsAreOmitted() {
        BulletSyncExtraRegistry.register(ID_A, bullet -> null);
        BulletSyncExtraRegistry.register(ID_B, bullet -> new byte[0]);

        byte[] payload = BulletSyncExtraRegistry.collect(bullet());
        assertEquals(0, payload.length, "empty contributions must not be framed");
    }

    @Test
    void throwingProviderIsSkippedWithoutCrashing() {
        byte[] healthy = new byte[] {5};
        BulletSyncExtraRegistry.register(ID_A, bullet -> {
            throw new IllegalStateException("deliberate test failure");
        });
        BulletSyncExtraRegistry.register(ID_B, bullet -> healthy);

        byte[][] collected = new byte[1][];
        assertDoesNotThrow(() -> collected[0] = BulletSyncExtraRegistry.collect(bullet()));

        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(collected[0]);
        assertEquals(1, split.size());
        assertArrayEquals(healthy, split.get(ID_B));
    }

    @Test
    void corruptedPayloadDegradesWithoutOverReading() {
        // Corrupted payload: count claims 3 entries but the body is empty.
        byte[] corrupted = new byte[] {(byte) 0x03};
        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(corrupted);
        assertTrue(split.isEmpty(), "a truncated payload degrades to an empty map instead of over-reading");
    }

    @Test
    void unknownIdIsSkippedByLengthAndLaterEntriesStillDecode() {
        assertEquals(0, BulletSyncExtraRegistry.collect(bullet()).length, "no providers -> empty payload");

        // Simulate a server with providers A and UNKNOWN while the client only
        // knows A and B: the unknown entry must be skipped by its length.
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1, 2});
        BulletSyncExtraRegistry.register(ID_B, bullet -> new byte[] {3});
        byte[] serverPayload = frame(
                entry(ID_UNKNOWN, new byte[] {7, 7, 7, 7}),
                entry(ID_A, new byte[] {1, 2}),
                entry(ID_B, new byte[] {3}));
        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(serverPayload);
        assertEquals(2, split.size(), "unknown ids are skipped, known ids still decode");
        assertArrayEquals(new byte[] {1, 2}, split.get(ID_A));
        assertArrayEquals(new byte[] {3}, split.get(ID_B));
        assertFalse(split.containsKey(ID_UNKNOWN));
    }

    @Test
    void clientWithExtraProviderIgnoresMissingServerEntries() {
        // Client knows A and B; the server only sends A.
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1, 2});
        BulletSyncExtraRegistry.register(ID_B, bullet -> new byte[] {3});
        byte[] serverPayload = frame(entry(ID_A, new byte[] {1, 2}));
        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(serverPayload);
        assertEquals(1, split.size());
        assertArrayEquals(new byte[] {1, 2}, split.get(ID_A));
        assertFalse(split.containsKey(ID_B));
    }

    @Test
    void handleCloseRemovesOnlyThatRegistration() {
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1});
        RegistrationHandle handleB = BulletSyncExtraRegistry.register(ID_B, bullet -> new byte[] {2});
        handleB.unregister();
        assertFalse(handleB.isActive());
        assertTrue(BulletSyncExtraRegistry.isRegistered(ID_A));
        assertFalse(BulletSyncExtraRegistry.isRegistered(ID_B));
        Map<ResourceLocation, byte[]> split = BulletSyncExtraRegistry.split(BulletSyncExtraRegistry.collect(bullet()));
        assertEquals(1, split.size());
        assertTrue(split.containsKey(ID_A));
    }

    @Test
    void hugeIdLengthVarIntDoesNotOverflowAndKeepsDecodedEntries() {
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1, 2});
        // count=2: a complete entry for A, then an id-length varint of 2147483647.
        // The old "pos + idLength > payload.length" check overflowed to negative
        // and let new String(...) throw StringIndexOutOfBoundsException.
        byte[] payload = concat(
                new byte[] {2},
                entry(ID_A, new byte[] {1, 2}),
                new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x07});
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(
                () -> BulletSyncExtraRegistry.split(payload),
                "an overflowing id length must degrade, not throw");
        assertEquals(1, split.size(), "the complete entry decoded before the corruption is kept");
        assertArrayEquals(new byte[] {1, 2}, split.get(ID_A));
        assertCorruptedWarnRecorded();
    }

    @Test
    void hugeBytesLengthVarIntDoesNotOverflowAndKeepsDecodedEntries() {
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1, 2});
        // count=2: a complete entry for A, then a well-formed id followed by a
        // length varint of 2147483647 (would have allocated/over-read).
        byte[] hugeLengthEntry = concat(
                new byte[] {(byte) 0x80, 0x01}, // id length 128
                new byte[128],
                new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x07});
        byte[] payload = concat(new byte[] {2}, entry(ID_A, new byte[] {1, 2}), hugeLengthEntry);
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(
                () -> BulletSyncExtraRegistry.split(payload),
                "an overflowing bytes length must degrade, not throw");
        assertEquals(1, split.size(), "the complete entry decoded before the corruption is kept");
        assertArrayEquals(new byte[] {1, 2}, split.get(ID_A));
        assertCorruptedWarnRecorded();
    }

    @Test
    void absurdEntryCountIsRejectedAsCorrupted() {
        byte[] payload = concat(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0x7F});
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(() -> BulletSyncExtraRegistry.split(payload));
        assertTrue(split.isEmpty(), "a count far above any legitimate provider list is corrupted");
        assertCorruptedWarnRecorded();
    }

    @Test
    void wrappedEntryCountIsRejectedAsCorruptedInsteadOfDecodingAsZero() {
        // 0x80 0x80 0x80 0x80 0x10 encodes 0x10 << 28: in 32-bit arithmetic that shift wraps to 0,
        // so the count silently meant "zero entries" and split returned an empty map without a WARN.
        byte[] payload = new byte[] {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x10};
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(() -> BulletSyncExtraRegistry.split(payload),
                "a wrapped entry count must degrade, not throw");
        assertTrue(split.isEmpty());
        assertCorruptedWarnRecorded();
    }

    @Test
    void wrappedIdLengthIsRejectedAsCorruptedInsteadOfDecodingAsEmptyId() {
        // count=1, an id-length varint that wraps to 0 in 32-bit arithmetic, then a well-formed
        // zero byte length: the old decoder read an empty id, skipped it and finished silently.
        byte[] payload = concat(
                new byte[] {1},
                new byte[] {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x10},
                new byte[] {0});
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(() -> BulletSyncExtraRegistry.split(payload),
                "a wrapped id length must degrade, not throw");
        assertTrue(split.isEmpty());
        assertCorruptedWarnRecorded();
    }

    @Test
    void wrappedBytesLengthIsRejectedAsCorruptedInsteadOfDecodingAsEmptyPayload() {
        BulletSyncExtraRegistry.register(ID_A, bullet -> new byte[] {1, 2});
        // count=1, a complete id for A, then a length varint that wraps to 0 in 32-bit arithmetic:
        // the old decoder accepted an empty payload for A without warning.
        byte[] payload = concat(
                new byte[] {1},
                utf(ID_A.toString()),
                new byte[] {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x10});
        Map<ResourceLocation, byte[]> split = assertDoesNotThrow(() -> BulletSyncExtraRegistry.split(payload),
                "a wrapped bytes length must degrade, not throw");
        assertTrue(split.isEmpty(), "the entry with the wrapped length must not be accepted");
        assertCorruptedWarnRecorded();
    }

    @Test
    void varintsBeyondIntegerMaxValueAreRejectedAsCorrupted() {
        // 0xFF 0xFF 0xFF 0xFF 0x0F = 4294967295 and 0xFF 0xFF 0xFF 0xFF 0x7F use bits outside
        // the 0x07 mask allowed in the fifth byte; six-byte encodings do not fit an int either.
        byte[][] outOfRange = {
                {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F},
                {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x7F},
                {(byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, (byte) 0x80, 0x01},
                {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0x87, 0x01}};
        for (byte[] varint : outOfRange) {
            RateLimitedLogger.resetForTests();
            Map<ResourceLocation, byte[]> split = assertDoesNotThrow(() -> BulletSyncExtraRegistry.split(varint),
                    "an out-of-range varint must degrade, not throw");
            assertTrue(split.isEmpty());
            assertCorruptedWarnRecorded();
        }
    }

    /** Asserts the corrupted-payload WARN key was recorded in the current rate-limit window. */
    private static void assertCorruptedWarnRecorded() {
        RateLimitedLogger.Decision decision = RateLimitedLogger.record(
                "bullet_sync_extra:corrupted", System.currentTimeMillis());
        assertFalse(decision.log(),
                "split must report corruption through the rate-limited WARN key");
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    // --- Framing helpers (independent of the production encoder) ----------

    private static byte[] entry(ResourceLocation id, byte[] bytes) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUtf(out, id.toString());
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
        return out.toByteArray();
    }

    private static byte[] utf(String value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUtf(out, value);
        return out.toByteArray();
    }

    private static byte[] frame(byte[]... entries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeVarInt(out, entries.length);
        for (byte[] e : entries) {
            out.writeBytes(e);
        }
        return out.toByteArray();
    }

    private static void writeUtf(ByteArrayOutputStream out, String value) {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.writeBytes(bytes);
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        int v = value;
        while ((v & ~0x7F) != 0) {
            out.write((v & 0x7F) | 0x80);
            v >>>= 7;
        }
        out.write(v);
    }
}
