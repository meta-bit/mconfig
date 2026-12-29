package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigFeature;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.interfaces.LayeredConfigurationInterface;
import org.metabit.platform.support.config.interfaces.ConfigFactoryContext;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;

/**
 * Internal utility to record events with level filtering and capacity management.
 */
public final class EventRecorder
{
    private EventRecorder() {}

    public static void record(ConfigEvent event, ConfigFactoryContext ctx)
        {
        if (event == null || ctx == null) return;

        String levelStr = ctx.getSettings().getString(ConfigFeature.EVENTS_DETAIL_LEVEL);
        if ("OFF".equalsIgnoreCase(levelStr)) return;

        if ("FAILURES_ONLY".equalsIgnoreCase(levelStr))
            {
            boolean isFailure = event.getSeverity() == ConfigEvent.Severity.ERROR
                    || (event.getDomain() == ConfigEvent.Domain.PARSE && (event.getKind() == ConfigEvent.Kind.FAILED_GENERIC || event.getKind() == ConfigEvent.Kind.UNSUPPORTED_SYNTAX))
                    || (event.getDomain() == ConfigEvent.Domain.WRITE && event.getKind() == ConfigEvent.Kind.REFUSED_NOT_WRITEABLE)
                    // a write that does not take effect, within its scope: silently wrong value otherwise (MLIB-191)
                    || (event.getKind() == ConfigEvent.Kind.SHADOWED && event.getSeverity() == ConfigEvent.Severity.WARNING)
                    || event.getKind() == ConfigEvent.Kind.SOURCE_UNAVAILABLE
                    || event.getKind() == ConfigEvent.Kind.SKIPPED_PERMISSION_DENIED // configuration missing, values look plausible (MLIB-194)
                    // found, but deliberately not used: configuration missing too (MLIB-211)
                    || (event.getKind() == ConfigEvent.Kind.IGNORED && event.getSeverity() == ConfigEvent.Severity.WARNING)
                    || event.getKind() == ConfigEvent.Kind.VALUE_REJECTED; // a misconfiguration, not detail (MLIB-172)
            if (!isFailure) return;
            }
        else if ("NORMAL".equalsIgnoreCase(levelStr))
            {
            // Keep high-signal items, avoid watcher churn
            boolean allow = (event.getSeverity() == ConfigEvent.Severity.ERROR
                    || event.getSeverity() == ConfigEvent.Severity.WARNING
                    || (event.getDomain() == ConfigEvent.Domain.MERGE && event.getKind() == ConfigEvent.Kind.OVERRIDE_APPLIED)
                    || (event.getDomain() == ConfigEvent.Domain.WRITE))
                    && (event.getDomain() != ConfigEvent.Domain.WATCHER);
            if (!allow) return;
            }
        else if ("VERBOSE".equalsIgnoreCase(levelStr))
            {
            // everything goes through
            }

        org.metabit.platform.support.config.ConfigEventList events = ctx.getEvents();
        if (events != null)
            {
            events.add(event);
            }
        }

    /**
     * report a source that could not be read: a WARNING in the log, and a {@link ConfigEvent.Kind#SOURCE_UNAVAILABLE} event.
     * Lower-precedence sources may then deliver the value; this makes it visible.
     *
     * @param ctx        the factory context; may be null (then nothing is reported)
     * @param location   the source; may be null if the whole storage is affected
     * @param detailCode stable machine-readable code, e.g. {@code VAULT_READ_FAILED}
     * @param message    human-readable message. Outside text in it must already be escaped with
     *                   {@link LogSafe#text(Object)}.
     */
    public static void recordSourceUnavailable(ConfigFactoryContext ctx, ConfigLocation location, String detailCode, String message)
        {
        if (ctx == null) return;
        String where = (location == null) ? "" : " (location "+LogSafe.text(location.toLocationString())+")";
        ConfigLoggingInterface logger = ctx.getLogger();
        if (logger != null)
            {
            logger.warn(message+where+"; lower-precedence sources may supply the values instead.");
            }
        record(ConfigEventBuilder.create()
                .severity(ConfigEvent.Severity.WARNING)
                .domain(ConfigEvent.Domain.DISCOVERY)
                .kind(ConfigEvent.Kind.SOURCE_UNAVAILABLE)
                .detailCode(detailCode)
                .message(message+where)
                .location(location)
                .scope((location == null) ? null : location.getScope())
                .remediation(ConfigEvent.Remediation.RETRY_LATER)
                .remediationMessage("Check that the source is reachable and the credentials are valid.")
                .build(), ctx);
        }

    public static void record(ConfigEvent event, LayeredConfigurationInterface config, ConfigFactoryContext ctx)
        {
        if (event == null || config == null || ctx == null) return;

        // Factory level recording
        record(event, ctx);

        // Configuration level recording
        // We use the same level filtering as for factory for now
        String levelStr = ctx.getSettings().getString(ConfigFeature.EVENTS_DETAIL_LEVEL);
        if ("OFF".equalsIgnoreCase(levelStr)) return;

        config.getEvents().add(event);
        }
}
//___EOF___
