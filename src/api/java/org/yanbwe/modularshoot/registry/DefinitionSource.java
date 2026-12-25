package org.yanbwe.modularshoot.registry;

/**
 * Origin of a definition resolved by {@link DefinitionResolver}.
 *
 * <p>The declaration order is also the precedence order: when several sources
 * define the same id, the constant with the higher {@link #priority()} wins
 * ({@code JAVA_API > PROVIDER > DATAPACK}).</p>
 */
public enum DefinitionSource {

    /** Loaded from datapack JSON into the dynamic definition registry. */
    DATAPACK(1),

    /** Registered through the Java API / {@code ModularShootAPI}. */
    JAVA_API(3),

    /** Supplied by a registered definition provider snapshot. */
    PROVIDER(2);

    private final int priority;

    DefinitionSource(int priority) {
        this.priority = priority;
    }

    /**
     * Returns the cross-source precedence rank; a higher value wins.
     *
     * @return the precedence rank
     */
    public int priority() {
        return priority;
    }
}
