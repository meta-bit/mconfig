package org.metabit.platform.support.config.schema;

/**
 * what happens when a configured value fails its schema check. Set per entry with the schema key
 * {@code ON_INVALID}; entries without it follow {@link org.metabit.platform.support.config.ConfigFeature#EXCEPTION_ON_INVALID_ENTRY}.
 * <p>
 * Either way the rejected value is reported: a WARNING in the log and a
 * {@link org.metabit.platform.support.config.ConfigEvent.Kind#VALUE_REJECTED} event.
 *
 * @since 0.9.0
 */
public enum InvalidValueHandling
{
    /**
     * ignore the value as if it were not set: a valid value from a lower-precedence location applies, else the
     * schema {@code DEFAULT}. If nothing valid remains, {@code EXCEPTION_ON_MISSING_ENTRY} decides between an
     * {@code INVALID_VALUE} exception and null.
     */
    FALLBACK,
    /**
     * reading the key throws {@code ConfigException} with reason {@code INVALID_VALUE} at once; neither lower
     * locations nor the {@code DEFAULT} are used.
     */
    FAIL
}
//___EOF___
