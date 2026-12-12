package org.metabit.platform.support.config.schema;

import java.util.Objects;

/**
 * the outcome of checking one configuration value against its schema entry: passed, or failed with a reason.
 * <p>
 * It never contains the value itself, which may be a secret; only the rule the value broke, as written in the
 * schema (a pattern, a range, the expected type).
 *
 * @since 0.9.0
 */
public final class ValidationResult
{
    /**
     * why a value was rejected.
     */
    public enum Reason
    {
        /** no entry to check (null). */
        NO_ENTRY,
        /** the value cannot be read as the type the schema declares. */
        TYPE,
        /** a list entry has fewer or more elements than its arity allows. */
        ARITY,
        /** a number lies outside the range given as {@code PATTERN}. */
        RANGE,
        /** the value is not one of the enumerated values given as {@code PATTERN}. */
        ENUM,
        /** the value does not match the regular expression given as {@code PATTERN}. */
        PATTERN,
        /** a named format given as {@code PATTERN} (email, size, duration, port) is not met. */
        FORMAT,
        /** a file path condition (EXISTS, IS_FILE, …) is not met. */
        PATH,
        /** a date/time condition (AFTER, BEFORE, REQUIRE_OFFSET) is not met. */
        TEMPORAL,
        /** the schema does not define the key, and strict schema mode refuses undefined keys. */
        UNDEFINED_KEY,
        /** a schema implementation that reports only pass/fail; the reason is not known. */
        UNSPECIFIED
    }

    /** the result for a value that passed. */
    public static final ValidationResult VALID = new ValidationResult(null, null);

    private final Reason reason;
    private final String rule;

    private ValidationResult(Reason reason, String rule)
        {
        this.reason = reason;
        this.rule = rule;
        }

    /**
     * a failed check.
     *
     * @param reason why it failed; not null.
     * @param rule   the rule from the schema the value broke, e.g. the pattern; may be null.
     * @return the result.
     */
    public static ValidationResult invalid(Reason reason, String rule)
        {
        return new ValidationResult(Objects.requireNonNull(reason, "reason"), rule);
        }

    /**
     * @return true if the value passed.
     */
    public boolean isValid()
        { return reason == null; }

    /**
     * @return why the value failed; null if it passed.
     */
    public Reason getReason()
        { return reason; }

    /**
     * @return the rule from the schema the value broke (pattern, range, expected type, …); null if passed or unknown.
     */
    public String getRule()
        { return rule; }

    @Override
    public String toString()
        {
        if (reason == null) return "VALID";
        return (rule == null) ? reason.name() : reason.name()+" "+rule;
        }
}
//___EOF___
