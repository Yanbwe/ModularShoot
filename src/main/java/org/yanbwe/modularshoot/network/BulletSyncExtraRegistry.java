package org.yanbwe.modularshoot.network;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.bullet.BulletRecord;
import org.yanbwe.modularshoot.extension.ExtensionInvoker;
import org.yanbwe.modularshoot.extension.RateLimitedLogger;
import org.yanbwe.modularshoot.registry.RegistrationHandle;

/**
 * Registry of {@link BulletSyncExtraProvider}s and the framed byte payload
 * codec for the bullet sync extension channel.
 *
 * <p>Wire framing of the {@code extra} payload carried by full/delta entries:</p>
 * <pre>
 *   varint providerCount
 *   providerCount × (utf providerId, varint byteLength, bytes)
 * </pre>
 *
 * <p>{@code utf} is a varint byte length followed by UTF-8 bytes; the provider
 * id is its {@link ResourceLocation} string form. The id is stable across
 * registration order and independent of which mods are installed, so a client
 * that does not know a provider simply skips its bytes (the length field lets
 * the decoder continue with the following entries). An empty payload
 * ({@code count = 0}) costs a single varint byte.</p>
 *
 * <p>All methods are static; the class is not instantiable.</p>
 */
public final class BulletSyncExtraRegistry {

    /** Upper bound of framed entries accepted from the wire; a payload claiming more is corrupted. */
    private static final int MAX_ENTRIES = 64;

    /** Empty payload shared instance (zero providers). */
    private static final byte[] EMPTY = new byte[0];

    /** One registered provider together with its stable wire identity. */
    private record Entry(ResourceLocation id, BulletSyncExtraProvider provider) {
    }

    /** Registered providers in registration order. */
    private static final CopyOnWriteArrayList<Entry> ENTRIES = new CopyOnWriteArrayList<>();

    private BulletSyncExtraRegistry() {
    }

    /**
     * Registers an extension-bytes provider under a stable id.
     *
     * <p>A second registration with the same id is rejected with
     * {@link IllegalArgumentException}; unregister the previous handle first.
     * The returned handle removes exactly this registration and is idempotent.</p>
     *
     * @param id       stable provider id sent on the wire; must not be {@code null}
     * @param provider the provider to register; must not be {@code null}
     * @return a handle that withdraws this registration
     * @throws IllegalArgumentException when {@code id} is already registered
     */
    public static RegistrationHandle register(ResourceLocation id, BulletSyncExtraProvider provider) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(provider, "provider");
        synchronized (ENTRIES) {
            for (Entry entry : ENTRIES) {
                if (entry.id().equals(id)) {
                    throw new IllegalArgumentException("Bullet sync extra provider already registered for id " + id);
                }
            }
            ENTRIES.add(new Entry(id, provider));
        }
        return RegistrationHandle.of("bullet_sync_extras", id,
                () -> ENTRIES.removeIf(entry -> entry.id().equals(id) && entry.provider() == provider));
    }

    /**
     * Returns the registered providers in registration order (read-only snapshot).
     */
    public static List<BulletSyncExtraProvider> getProviders() {
        List<BulletSyncExtraProvider> providers = new ArrayList<>(ENTRIES.size());
        for (Entry entry : ENTRIES) {
            providers.add(entry.provider());
        }
        return Collections.unmodifiableList(providers);
    }

    /** Returns the registered provider ids in registration order (read-only snapshot). */
    public static List<ResourceLocation> getRegisteredIds() {
        List<ResourceLocation> ids = new ArrayList<>(ENTRIES.size());
        for (Entry entry : ENTRIES) {
            ids.add(entry.id());
        }
        return Collections.unmodifiableList(ids);
    }

    /** Returns whether a provider is registered under {@code id}. */
    public static boolean isRegistered(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        for (Entry entry : ENTRIES) {
            if (entry.id().equals(id)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects every provider's extension bytes for a bullet into one framed
     * payload (server side). Providers returning {@code null}/empty are omitted.
     * Each provider runs through {@link ExtensionInvoker}: an exception is logged
     * (rate-limited) and skipped, so a faulty provider cannot break bullet sync.
     *
     * @param bullet the server-side bullet being synced; must not be {@code null}
     * @return the framed payload, or a shared empty array when no provider
     *         contributes data
     */
    public static byte[] collect(BulletRecord bullet) {
        Objects.requireNonNull(bullet, "bullet");
        List<byte[]> segments = null;
        List<ResourceLocation> ids = null;
        for (Entry entry : ENTRIES) {
            byte[] bytes = ExtensionInvoker.invoke(
                    "bullet_sync_extra:" + entry.id(),
                    () -> entry.provider().collect(bullet),
                    null);
            if (bytes == null || bytes.length == 0) {
                continue;
            }
            if (segments == null) {
                segments = new ArrayList<>(2);
                ids = new ArrayList<>(2);
            }
            segments.add(bytes);
            ids.add(entry.id());
        }
        if (segments == null) {
            return EMPTY;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(32);
        writeVarInt(out, segments.size());
        for (int s = 0; s < segments.size(); s++) {
            writeUtf(out, ids.get(s).toString());
            byte[] bytes = segments.get(s);
            writeVarInt(out, bytes.length);
            out.write(bytes, 0, bytes.length);
        }
        return out.toByteArray();
    }

    /**
     * Splits a framed payload back into provider id → bytes (client side).
     * Entries whose id is not registered locally are skipped by their length
     * field and decoding continues with the next entry. A corrupted or truncated
     * payload degrades to the entries decoded so far with a rate-limited WARN
     * instead of throwing.
     *
     * @param payload the framed extra payload; may be {@code null} or empty
     * @return a map of registered provider id to bytes; empty when the payload is
     *         empty or corrupted before the first complete entry
     */
    public static Map<ResourceLocation, byte[]> split(byte[] payload) {
        if (payload == null || payload.length == 0) {
            return Map.of();
        }
        Map<ResourceLocation, byte[]> result = new LinkedHashMap<>();
        Cursor cursor = new Cursor();
        int count = readVarInt(payload, cursor);
        if (count < 0) {
            warnCorrupted();
            return Map.of();
        }
        if (count > MAX_ENTRIES) {
            warnCorrupted();
            return result;
        }
        for (int i = 0; i < count; i++) {
            int idLength = readVarInt(payload, cursor);
            // Bound checks are written as "len > remaining" so no int addition can
            // overflow for untrusted length fields.
            if (idLength < 0 || idLength > payload.length - cursor.pos) {
                warnCorrupted();
                return result;
            }
            String idString = new String(payload, cursor.pos, idLength, StandardCharsets.UTF_8);
            cursor.pos += idLength;
            int length = readVarInt(payload, cursor);
            if (length < 0 || length > payload.length - cursor.pos) {
                warnCorrupted();
                return result;
            }
            byte[] bytes = new byte[length];
            System.arraycopy(payload, cursor.pos, bytes, 0, length);
            cursor.pos += length;
            ResourceLocation id = ResourceLocation.tryParse(idString);
            if (id != null && isRegistered(id)) {
                result.put(id, bytes);
            }
        }
        return result;
    }

    /** Cursor over the untrusted payload; every read advances it past the consumed bytes. */
    private static final class Cursor {
        int pos;
    }

    private static void warnCorrupted() {
        RateLimitedLogger.warn("bullet_sync_extra:corrupted",
                "Corrupted bullet sync extra payload; degrading to the entries decoded so far.");
    }

    private static void writeUtf(ByteArrayOutputStream out, String value) {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        writeVarInt(out, bytes.length);
        out.write(bytes, 0, bytes.length);
    }

    private static void writeVarInt(ByteArrayOutputStream out, int value) {
        while ((value & ~0x7F) != 0) {
            out.write((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.write(value);
    }

    /**
     * Reads a varint from {@code payload} starting at {@code cursor.pos}; advances the cursor past
     * the consumed bytes. The value is accumulated in a {@code long}; a negative result means the
     * encoding is malformed: truncated, longer than five bytes, or a value above
     * {@link Integer#MAX_VALUE}. The fifth byte may only contribute bits 28..30 (mask {@code 0x07});
     * a continuation bit or any higher payload bit there would overflow an {@code int} and is
     * rejected instead of wrapping around.
     */
    private static int readVarInt(byte[] payload, Cursor cursor) {
        long value = 0L;
        for (int shift = 0; shift <= 28; shift += 7) {
            if (cursor.pos >= payload.length) {
                return -1;
            }
            int b = payload[cursor.pos++] & 0xFF;
            if (shift == 28 && (b & 0xF8) != 0) {
                return -1;
            }
            value |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) {
                return value > Integer.MAX_VALUE ? -1 : (int) value;
            }
        }
        return -1;
    }

    /** Returns the number of bytes {@link #writeVarInt} writes for the value. */
    private static int varIntSize(int value) {
        int size = 1;
        while ((value & ~0x7F) != 0) {
            size++;
            value >>>= 7;
        }
        return size;
    }

    /**
     * Clears all registered providers (test isolation only; not part of the
     * public extension contract).
     */
    static void clear() {
        ENTRIES.clear();
    }
}
