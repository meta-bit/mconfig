package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigEvent.Domain;
import org.metabit.platform.support.config.ConfigEvent.Kind;
import org.metabit.platform.support.config.ConfigEvent.Remediation;
import org.metabit.platform.support.config.ConfigEvent.Severity;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;

import java.time.Instant;
import java.util.Map;

/**
 * Builds an immutable {@link ConfigEvent}. Severity, domain and kind are required; the timestamp defaults to now,
 * the remediation to {@code NONE}.
 * <p>
 * Outside text in the message must already be escaped with {@link LogSafe#text(Object)}. To record the event, hand
 * it to {@link EventRecorder}.
 */
public final class ConfigEventBuilder
{
    Instant             timestamp;
    Severity            severity;
    Domain              domain;
    Kind                kind;
    String              detailCode;
    String              message;
    ConfigLocation      location;
    ConfigScope         scope;
    String              configName;
    String              keyPath;
    String              formatId;
    Map<String, String> attributes;
    Throwable           cause;
    Remediation         remediation;
    String              remediationMessage;

    private ConfigEventBuilder() { }

    /** @return a new, empty builder. */
    public static ConfigEventBuilder create() { return new ConfigEventBuilder(); }

    public ConfigEventBuilder timestamp(Instant timestamp) { this.timestamp = timestamp; return this; }
    public ConfigEventBuilder severity(Severity severity) { this.severity = severity; return this; }
    public ConfigEventBuilder domain(Domain domain) { this.domain = domain; return this; }
    public ConfigEventBuilder kind(Kind kind) { this.kind = kind; return this; }
    public ConfigEventBuilder detailCode(String detailCode) { this.detailCode = detailCode; return this; }
    public ConfigEventBuilder message(String message) { this.message = message; return this; }
    public ConfigEventBuilder location(ConfigLocation location) { this.location = location; return this; }
    public ConfigEventBuilder scope(ConfigScope scope) { this.scope = scope; return this; }
    public ConfigEventBuilder configName(String configName) { this.configName = configName; return this; }
    public ConfigEventBuilder keyPath(String keyPath) { this.keyPath = keyPath; return this; }
    public ConfigEventBuilder formatId(String formatId) { this.formatId = formatId; return this; }
    /** @param attributes copied at {@link #build()}; the event holds an unmodifiable copy. */
    public ConfigEventBuilder attributes(Map<String, String> attributes) { this.attributes = attributes; return this; }
    public ConfigEventBuilder cause(Throwable cause) { this.cause = cause; return this; }
    public ConfigEventBuilder remediation(Remediation remediation) { this.remediation = remediation; return this; }
    public ConfigEventBuilder remediationMessage(String remediationMessage) { this.remediationMessage = remediationMessage; return this; }

    /**
     * @return the event.
     * @throws NullPointerException if severity, domain or kind is missing.
     */
    public ConfigEvent build()
        { return new ConfigEventImpl(this); }
}
//___EOF___
