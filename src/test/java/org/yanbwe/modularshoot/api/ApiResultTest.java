package org.yanbwe.modularshoot.api;

import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ApiResultTest {
    @Test
    void successCarriesValueAndNoError() {
        ApiResult<String> result = ApiResult.success("ok");
        assertTrue(result.isSuccess());
        assertFalse(result.isFailure());
        assertEquals("ok", result.orElseThrow());
        assertEquals("ok", result.value().orElseThrow());
        assertNull(result.errorCode());
        assertTrue(result.message().isEmpty());
        assertNull(result.messageOrNull());
        assertEquals("ok", result.orElse("fallback"));
    }

    @Test
    void failureCarriesCodeAndLocalizableMessage() {
        Component message = Component.translatable("modularshoot.api.error.read_only");
        ApiResult<String> result = ApiResult.failure(ApiErrorCode.READ_ONLY, message);
        assertTrue(result.isFailure());
        assertFalse(result.isSuccess());
        assertEquals(ApiErrorCode.READ_ONLY, result.errorCode());
        assertEquals(message, result.messageOrNull());
        assertNull(result.valueOrNull());
        assertThrows(IllegalStateException.class, result::orElseThrow);
        assertEquals("fallback", result.orElse("fallback"));
    }

    @Test
    void failureMayOmitMessage() {
        ApiResult<Void> result = ApiResult.failure(ApiErrorCode.LOCKED);
        assertTrue(result.isFailure());
        assertEquals(ApiErrorCode.LOCKED, result.errorCode());
        assertTrue(result.message().isEmpty());
        assertNull(result.messageOrNull());
    }

    @Test
    void resultIsValueObject() {
        assertEquals(ApiResult.success("a"), ApiResult.success("a"));
        assertEquals(ApiResult.success("a").hashCode(), ApiResult.success("a").hashCode());
        assertEquals(ApiResult.failure(ApiErrorCode.LOCKED), ApiResult.failure(ApiErrorCode.LOCKED));
        assertNotEquals(ApiResult.success("a"), ApiResult.success("b"));
        assertNotEquals(ApiResult.success("a"), ApiResult.failure(ApiErrorCode.INTERNAL_ERROR));
    }

    @Test
    void facadeDiscoversRuntimeThroughServiceLoader() {
        assertNotNull(ModularShootAPI.createBulletSnapshot(),
                "META-INF/services must expose the API runtime implementation");
        assertTrue(ModularShootAPI.getDefinitionGeneration() >= 0);
    }
}
