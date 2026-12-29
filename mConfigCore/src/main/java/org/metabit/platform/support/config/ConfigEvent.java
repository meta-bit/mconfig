/*
 * Copyright (c) 2018-2026 metabit GmbH.
 * Licensed under the mConfig Design Integrity License (v0.7.26 - 1.0.0-pre),
 * based on the Polyform Shield License 1.0.0.
 * See mConfigCore/LICENSE.md for details.
 */
package org.metabit.platform.support.config;

import java.time.Instant;
import java.util.Map;

/**
 * if something happens which is not an Exception (interrupting program flow),
 * but not debug output for programmers either (which would go to logging).
 * These events are something in between which you may want to evaluate
 * from caller code under some circumstances and communicate accordingly.
 * <p>
 * API stability: <b>evolving</b>. May change within 0.9.x, with a deprecation first (new kinds and fields are
 * added as events are extended).
 */
public interface ConfigEvent
{
    /**
     * @return the time when this event occurred.
     */
    Instant getTimestamp();

    /**
     * @return the severity of this event.
     */
    Severity getSeverity();

    /**
     * @return the domain this event belongs to.
     */
    Domain getDomain();

    /**
     * @return the specific kind of event within the domain.
     */
    Kind getKind();

    /**
     * @return a stable machine-readable code for this specific event type.
     */
    String getDetailCode();

    /**
     * @return a human-readable message describing the event.
     */
    String getMessage();

    /**
     * @return the location where this event originated, or null if global/unknown.
     */
    ConfigLocation getLocation();

    /**
     * @return the configuration scope associated with this event, or null if not applicable.
     */
    ConfigScope getScope();

    /**
     * @return the name of the configuration this event relates to, or null if not applicable.
     */
    String getConfigName();

    /**
     * @return the key path within the configuration this event relates to, or null if not applicable.
     */
    String getKeyPath();

    /**
     * @return the format identifier associated with this event, or null if not applicable.
     */
    String getFormatId();

    /**
     * @return an unmodifiable map of additional attributes.
     */
    Map<String, String> getAttributes();

    /**
     * @return the underlying cause of this event, or null if none.
     */
    Throwable getCause();

    /**
     * @return a programmatic remediation hint.
     */
    Remediation getRemediation();

    /**
     * @return a free-form human-readable remediation message.
     */
    String getRemediationMessage();

    enum Severity
    {
        INFO,
        NOTICE,
        WARNING,
        ERROR
    }

    enum Domain
    {
        DISCOVERY,
        PARSE,
        VALIDATION,
        MERGE,
        WRITE,
        RELOAD,
        WATCHER,
        POLICY,
        OTHER
    }

    enum Kind
    {
        // DISCOVERY
        SKIPPED_UNREADABLE,
        SKIPPED_PERMISSION_DENIED,
        FORMAT_AMBIGUOUS,
        /**
         * a source could not be read (unreachable, access refused, failed to start).
         * Lower-precedence sources may then supply the value instead.
         * @since 0.8.16
         */
        SOURCE_UNAVAILABLE,
        /**
         * something mConfig found was deliberately not used, because a setting or rule excludes it; lower-precedence
         * sources may then supply the value instead. The detail code names what was ignored and why, e.g.
         * {@code JAR_SHARED_LEVEL_DEPENDENCY_IGNORED} (a file at the shared class path level in a dependency JAR,
         * with {@code JAR_SHARED_LEVEL_APPLICATION_ONLY}). Unlike {@code SKIPPED_*}, the thing could be read; unlike
         * {@code VALUE_REJECTED}, no check failed. The WARNING is recorded also at {@code EVENTS_DETAIL_LEVEL}
         * {@code FAILURES_ONLY}.
         * @since 0.9.2
         */
        IGNORED,

        // PARSE
        FAILED_GENERIC,
        UNSUPPORTED_SYNTAX,
        TRAILING_COMMA,
        INVALID_COMMENT,
        INVALID_ENCODING,

        // VALIDATION
        SCHEMA_WARNING,
        SCHEMA_ERROR,
        DEFAULT_APPLIED,
        DEPRECATED_FIELD,
        /**
         * a configured value failed its schema check and was not used. Attributes: {@code reason}, {@code rule},
         * {@code usedInstead} ({@code LOWER_LAYER}, {@code DEFAULT}, {@code NONE}), {@code usedInsteadLocation},
         * {@code onInvalid}, and {@code value} ({@code [REDACTED]} for confidential entries).
         * Recorded at every {@code EVENTS_DETAIL_LEVEL} except OFF.
         * @since 0.9.0
         */
        VALUE_REJECTED,

        // MERGE
        OVERRIDE_APPLIED,
        CONFLICT_RESOLVED,

        // WRITE
        REFUSED_NOT_WRITEABLE,
        BLOCKED_POLICY,
        FAILED_CONVERSION,
        /**
         * a value was written and stored, but a higher-ranked layer holds the same key, so reading it returns that
         * layer's value instead. Severity WARNING if that layer is in the scope written to (typically a read-only
         * file ranking higher), INFO if it is in a higher scope. Attributes: {@code shadowingLocation},
         * {@code shadowingScope}; never a value. The event's location is where the value was written.
         * Detail code {@code WRITE_SHADOWED}; the WARNING is recorded also at {@code EVENTS_DETAIL_LEVEL}
         * {@code FAILURES_ONLY}.
         * @since 0.9.1
         */
        SHADOWED,

        // RELOAD
        APPLIED,
        NO_CHANGES,

        // WATCHER
        SOURCE_CHANGE_DETECTED,
        DEBOUNCE_SUPPRESSED,

        // POLICY
        ENFORCED,

        // OTHER
        MISC
    }

    enum Remediation
    {
        NONE,
        CHANGE_FORMAT,
        FIX_SYNTAX,
        CHECK_PERMISSIONS,
        ADJUST_SCOPE,
        RENAME_EXTENSION,
        RETRY_LATER,
        /**
         * correct a configured value so that it meets its schema.
         * @since 0.9.0
         */
        FIX_VALUE,
        REPORT_BUG
    }
}
//___EOF___
