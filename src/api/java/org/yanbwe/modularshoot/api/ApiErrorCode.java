package org.yanbwe.modularshoot.api;

/**
 * Stable machine-readable error codes returned by {@link ApiResult}.
 */
public enum ApiErrorCode {
    NO_MATCHING_TYPE,
    SLOTS_FULL,
    LOCKED,
    ALREADY_INSTALLED,
    PLUGIN_NOT_FOUND,
    NOT_A_GUN,
    NOT_A_PLUGIN,
    GUN_NOT_FOUND,
    MISSING_GUN_DATA,
    READ_ONLY,
    STATE_NOT_REGISTERED,
    WRONG_DOMAIN,
    TYPE_MISMATCH,
    INVALID_VALUE,
    EXCLUSIVE_GROUP_CONFLICT,
    CANCELLED,
    WOULD_OVERFLOW,
    NO_CANDIDATE,
    INSTANCE_NOT_FOUND,
    INVALID_ARGUMENT,
    INTERNAL_ERROR
}
