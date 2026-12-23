package org.metabit.platform.support.config.impl;

import org.metabit.platform.support.config.ConfigEvent;
import org.metabit.platform.support.config.ConfigLocation;
import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.ConfigWriteResult;

import java.util.Collections;
import java.util.List;

/**
 * Immutable {@link ConfigWriteResult}; holds references to existing objects only (locations, events), no values.
 */
final class WriteResult implements ConfigWriteResult
{
    private final ConfigLocation    location;
    private final ConfigScope       scope;
    private final boolean           created;
    private final ConfigLocation    shadowingLocation;
    private final List<ConfigEvent> events;

    WriteResult(ConfigLocation location, ConfigScope scope, boolean created, ConfigLocation shadowingLocation, ConfigEvent event)
        {
        this.location = location;
        this.scope = scope;
        this.created = created;
        this.shadowingLocation = shadowingLocation;
        this.events = (event == null) ? Collections.emptyList() : Collections.singletonList(event);
        }

    @Override public ConfigLocation getLocation() { return location; }
    @Override public ConfigScope getScope() { return scope; }
    @Override public boolean isCreated() { return created; }
    @Override public boolean isEffective() { return shadowingLocation == null; }
    @Override public ConfigLocation getShadowingLocation() { return shadowingLocation; }
    @Override public List<ConfigEvent> getEvents() { return events; }

    @Override
    public String toString()
        {
        return "ConfigWriteResult{scope="+scope+", location="+((location == null) ? null : location.toLocationString())
                +", created="+created+((shadowingLocation == null) ? ", effective" : ", shadowed by "+shadowingLocation.toLocationString())+"}";
        }
}
//___EOF___
