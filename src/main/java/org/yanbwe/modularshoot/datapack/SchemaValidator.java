package org.yanbwe.modularshoot.datapack;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import org.yanbwe.modularshoot.config.ModularShootCommonConfig;

/**
 * Unknown-field validator working on raw datapack JSON.
 *
 * <p>DFU record codecs silently ignore keys they do not declare. This class
 * mirrors the declared field sets of every framework codec and walks each
 * JSON object recursively, reporting undeclared keys with their RFC 6901
 * style field path. It runs only on the validation path; normal registry
 * decoding is still performed by the codecs.</p>
 *
 * <p>Unknown fields are {@code WARN} by default and {@code ERROR} when
 * {@code modularshoot.strict_data} is enabled. The check never rejects or
 * mutates an entry.</p>
 */
public final class SchemaValidator {

    private static final Set<String> GUN_FIELDS = Set.of(
            "name", "texture", "shoot_texture", "shoot_texture_mode", "texture_scale",
            "stats", "traits", "slots", "sounds", "bullet_style", "variants",
            "extra_values", "sound_range", "attribute_mount");
    private static final Set<String> PLUGIN_FIELDS = Set.of(
            "tags", "priority", "item_icon", "texture_scale", "modifiers", "traits",
            "exclusive_group", "bullet_style", "texture_overlay", "gun_outline",
            "extra_values", "name", "brief", "description", "color", "adds_slots",
            "adds_variants", "visual_priority");
    private static final Set<String> PLUGIN_TYPE_FIELDS = Set.of("tags", "priority", "name", "color");
    private static final Set<String> TRAIT_FIELDS = Set.of(
            "default_value", "description", "name", "color", "brief", "force_show",
            "priority", "visual_modifiers");
    private static final Set<String> STATE_FIELDS = Set.of(
            "domain", "value_type", "default_value", "display", "visual_modifiers");
    private static final Set<String> STATE_DISPLAY_FIELDS = Set.of(
            "name", "color", "format", "priority", "hide_default");
    private static final Set<String> STATE_VISUAL_MODIFIER_FIELDS = Set.of("condition", "modifiers");
    private static final Set<String> VISUAL_CONDITION_FIELDS = Set.of("state", "domain", "op", "value");
    private static final Set<String> ATTRIBUTE_META_FIELDS = Set.of(
            "binds", "default_value", "entity_types", "description", "color", "priority",
            "force_show", "unit");
    private static final Set<String> VARIANT_FIELDS = Set.of(
            "base_weight", "traits", "stats", "damage_type", "bullet_style_override");
    private static final Set<String> GUN_ITEM_FIELDS = Set.of("item", "gun");
    private static final Set<String> PLUGIN_ITEM_FIELDS = Set.of("item", "plugin");
    private static final Set<String> SHOOTER_FIELDS = Set.of(
            "stats", "traits", "bullet_style", "shoot_sound", "attribute_binds");
    private static final Set<String> SHOOT_SOUND_FIELDS = Set.of("id", "volume", "pitch");
    private static final Set<String> MODIFIER_ENTRY_FIELDS = Set.of("attribute", "operation", "value");
    private static final Set<String> BULLET_STYLE_FIELDS = Set.of("base", "modifiers");
    private static final Set<String> BULLET_STYLE_BASE_FIELDS = Set.of("render_mode", "texture", "model");
    private static final Set<String> TEXTURE_OVERLAY_FIELDS = Set.of(
            "texture", "layer", "alignment", "fit", "tint", "blend", "outline");
    private static final Set<String> OUTLINE_FIELDS = Set.of("color", "alpha", "width");
    private static final Set<String> MODIFIER_TYPE_FIELDS = Set.of("type");
    private static final Set<String> SCALE_MODIFIER_FIELDS = Set.of("type", "value");
    private static final Set<String> TINT_MODIFIER_FIELDS = Set.of("type", "color");
    private static final Set<String> ATTACH_LAYER_FIELDS = Set.of(
            "type", "render_mode", "texture", "model", "follow_rotation", "follow_scale",
            "offset", "scale", "tint");

    private final String registry;
    private final ResourceLocation id;
    private final boolean strict;
    private final List<DiagnosticIssue> issues = new ArrayList<>();

    private SchemaValidator(String registry, ResourceLocation id, boolean strict) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.id = Objects.requireNonNull(id, "id");
        this.strict = strict;
    }

    /**
     * Returns whether strict data mode is enabled in the loaded config. Falls
     * back to {@code false} when configs are not yet available (headless
     * tests), which is also the config default.
     *
     * @return the configured strict flag
     */
    public static boolean isStrictDataEnabled() {
        try {
            return ModularShootCommonConfig.isStrictDataEnabled();
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Scans one raw JSON document for unknown fields.
     *
     * @param registry registry path or diagnostic table name (e.g. {@code guns})
     * @param id       entry resource id
     * @param json     raw JSON document
     * @param strict   whether unknown fields are errors instead of warnings
     * @return immutable list of unknown-field issues in document order
     */
    public static List<DiagnosticIssue> validate(
            String registry, ResourceLocation id, JsonElement json, boolean strict) {
        SchemaValidator validator = new SchemaValidator(registry, id, strict);
        if (json != null && json.isJsonObject()) {
            validator.scanRoot(json.getAsJsonObject());
        }
        return List.copyOf(validator.issues);
    }

    private void scanRoot(JsonObject root) {
        switch (registry) {
            case "guns" -> scanGun(root);
            case "plugins" -> scanPlugin(root);
            case "plugin_types" -> checkFields(root, "", PLUGIN_TYPE_FIELDS);
            case "traits" -> scanTrait(root);
            case "states" -> scanState(root);
            case "attribute_meta" -> checkFields(root, "", ATTRIBUTE_META_FIELDS);
            case "variants" -> scanVariant(root);
            case "gun_items" -> checkFields(root, "", GUN_ITEM_FIELDS);
            case "plugin_items" -> checkFields(root, "", PLUGIN_ITEM_FIELDS);
            case "shooters" -> scanShooter(root);
            default -> {
                // No schema is declared for this table.
            }
        }
    }

    private void scanGun(JsonObject obj) {
        checkFields(obj, "", GUN_FIELDS);
        scanOptional(obj, "bullet_style", this::scanBulletStyle);
        scanOptional(obj, "texture_overlay", this::scanOverlay);
    }

    private void scanPlugin(JsonObject obj) {
        checkFields(obj, "", PLUGIN_FIELDS);
        scanOptional(obj, "bullet_style", this::scanBulletStyle);
        scanOptional(obj, "texture_overlay", this::scanOverlay);
        scanOptional(obj, "gun_outline", this::scanOutline);
        JsonElement modifiers = obj.get("modifiers");
        if (modifiers != null && modifiers.isJsonArray()) {
            scanObjectArray(modifiers.getAsJsonArray(), "/modifiers", MODIFIER_ENTRY_FIELDS);
        }
    }

    private void scanTrait(JsonObject obj) {
        checkFields(obj, "", TRAIT_FIELDS);
        JsonElement visual = obj.get("visual_modifiers");
        if (visual != null) {
            scanModifierList(visual, "/visual_modifiers");
        }
    }

    private void scanState(JsonObject obj) {
        checkFields(obj, "", STATE_FIELDS);
        scanOptional(obj, "display", (element, pointer) -> {
            if (element.isJsonObject()) {
                checkFields(element.getAsJsonObject(), pointer, STATE_DISPLAY_FIELDS);
            }
        });
        JsonElement visual = obj.get("visual_modifiers");
        if (visual == null || !visual.isJsonArray()) {
            return;
        }
        JsonArray array = visual.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            if (!entry.isJsonObject()) {
                continue;
            }
            String pointer = "/visual_modifiers/" + i;
            JsonObject wrapper = entry.getAsJsonObject();
            checkFields(wrapper, pointer, STATE_VISUAL_MODIFIER_FIELDS);
            JsonElement condition = wrapper.get("condition");
            if (condition != null && condition.isJsonObject()) {
                checkFields(condition.getAsJsonObject(), pointer + "/condition",
                        VISUAL_CONDITION_FIELDS);
            }
            JsonElement modifiers = wrapper.get("modifiers");
            if (modifiers != null) {
                scanModifierList(modifiers, pointer + "/modifiers");
            }
        }
    }

    private void scanVariant(JsonObject obj) {
        checkFields(obj, "", VARIANT_FIELDS);
        scanOptional(obj, "bullet_style_override", this::scanBulletStyle);
    }

    private void scanShooter(JsonObject obj) {
        checkFields(obj, "", SHOOTER_FIELDS);
        scanOptional(obj, "bullet_style", this::scanBulletStyle);
        scanOptional(obj, "shoot_sound", (element, pointer) -> {
            if (element.isJsonObject()) {
                checkFields(element.getAsJsonObject(), pointer, SHOOT_SOUND_FIELDS);
            }
        });
    }

    private void scanBulletStyle(JsonElement element, String pointer) {
        if (!element.isJsonObject()) {
            return;
        }
        JsonObject obj = element.getAsJsonObject();
        checkFields(obj, pointer, BULLET_STYLE_FIELDS);
        JsonElement base = obj.get("base");
        if (base != null && base.isJsonObject()) {
            checkFields(base.getAsJsonObject(), pointer + "/base", BULLET_STYLE_BASE_FIELDS);
        }
        JsonElement modifiers = obj.get("modifiers");
        if (modifiers != null) {
            scanModifierList(modifiers, pointer + "/modifiers");
        }
    }

    private void scanOverlay(JsonElement element, String pointer) {
        if (!element.isJsonObject()) {
            return;
        }
        JsonObject obj = element.getAsJsonObject();
        checkFields(obj, pointer, TEXTURE_OVERLAY_FIELDS);
        scanOptional(obj, "outline", this::scanOutline);
    }

    private void scanOutline(JsonElement element, String pointer) {
        if (element.isJsonObject()) {
            checkFields(element.getAsJsonObject(), pointer, OUTLINE_FIELDS);
        }
    }

    private void scanModifierList(JsonElement element, String pointer) {
        if (!element.isJsonArray()) {
            return;
        }
        JsonArray array = element.getAsJsonArray();
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            if (!entry.isJsonObject()) {
                continue;
            }
            JsonObject modifier = entry.getAsJsonObject();
            String type = stringValue(modifier.get("type"));
            Set<String> fields = switch (type == null ? "" : type) {
                case "scale" -> SCALE_MODIFIER_FIELDS;
                case "tint" -> TINT_MODIFIER_FIELDS;
                case "attach_layer" -> ATTACH_LAYER_FIELDS;
                default -> null;
            };
            if (fields != null) {
                checkFields(modifier, pointer + "/" + i, fields);
            }
        }
    }

    private void scanObjectArray(JsonArray array, String pointer, Set<String> allowed) {
        for (int i = 0; i < array.size(); i++) {
            JsonElement entry = array.get(i);
            if (entry.isJsonObject()) {
                checkFields(entry.getAsJsonObject(), pointer + "/" + i, allowed);
            }
        }
    }

    private void scanOptional(JsonObject parent, String field,
                              java.util.function.BiConsumer<JsonElement, String> scanner) {
        JsonElement value = parent.get(field);
        if (value != null) {
            scanner.accept(value, "/" + escapeToken(field));
        }
    }

    private static String stringValue(JsonElement element) {
        if (element == null || !element.isJsonPrimitive()
                || !element.getAsJsonPrimitive().isString()) {
            return null;
        }
        return element.getAsString();
    }

    private void checkFields(JsonObject obj, String pointer, Set<String> allowed) {
        for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
            if (!allowed.contains(entry.getKey())) {
                reportUnknown(pointer + "/" + escapeToken(entry.getKey()), entry.getKey());
            }
        }
    }

    private void reportUnknown(String pointer, String field) {
        DiagnosticIssue.Severity severity = strict
                ? DiagnosticIssue.Severity.ERROR : DiagnosticIssue.Severity.WARN;
        String message = "Unknown field '" + field + "' is not declared by the " + registry
                + " codec and is ignored" + (strict ? " (strict_data)." : ".");
        issues.add(new DiagnosticIssue(severity, registry, id, pointer,
                DiagnosticIssue.CODE_UNKNOWN_FIELD, message));
    }

    private static String escapeToken(String token) {
        return token.replace("~", "~0").replace("/", "~1");
    }
}
