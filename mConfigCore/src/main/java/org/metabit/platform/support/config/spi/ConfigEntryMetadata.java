package org.metabit.platform.support.config.spi;

import org.metabit.platform.support.config.ConfigScope;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;


/**
 * Where an entry comes from, its schema specification and comment.
 * <p>
 * An entry read from a layer holds that layer; its location is the layer's location, and writing the entry back
 * goes to that layer. An entry without a layer (schema defaults, views, entries made in code) may hold a location
 * only, or nothing.
 *
 * @author jwilkes
 */
public class ConfigEntryMetadata
{
private final ConfigLayerInterface     layer;
private final ConfigStorageLocation    location;
private ConfigEntrySpecification       specification;
private String                         comment;

/**
 * Metadata of an entry read from a layer.
 * The location is taken from the layer when asked for, so a layer may pass itself while it is being constructed.
 *
 * @param layer the layer the entry belongs to; may be null.
 * @return new metadata
 */
public static ConfigEntryMetadata ofLayer(ConfigLayerInterface layer)
    {
    return new ConfigEntryMetadata(layer, null);
    }

/**
 * Metadata of an entry that has a location but no layer.
 *
 * @param location the location the entry comes from; may be null.
 */
public ConfigEntryMetadata(ConfigStorageLocation location)
    {
    this(null, location);
    }

private ConfigEntryMetadata(ConfigLayerInterface layer, ConfigStorageLocation location)
    {
    this.layer = layer;
    this.location = location;
    }

/**
 * @return the layer's location if the entry has a layer, otherwise the location given; may be null.
 */
public ConfigStorageLocation getLocation()
    {
    return (layer != null) ? layer.getLocation() : location;
    }

/**
 * @return the layer the entry belongs to, or null.
 */
public ConfigLayerInterface getLayer() { return layer; }

/**
 * @return the scope of the location; null for an entry that was not read from a location
 *         (e.g. an override given in code).
 */
public ConfigScope getScope()
    {
    ConfigStorageLocation loc = getLocation();
    return (loc != null) ? loc.getScope() : null;
    }

/**
 * <p>Getter for the field <code>specification</code>.</p>
 */
public ConfigEntrySpecification getSpecification()
    {
    return specification;
    }

/**
 * <p>Setter for the field <code>specification</code>.</p>
 */
    public void setSpecification(ConfigEntrySpecification specification)
        {
        this.specification = specification;
        }

    /**
     * <p>Getter for the field <code>comment</code>.</p>
     */
    public String getComment()
        {
        return comment;
        }

    /**
     * <p>Setter for the field <code>comment</code>.</p>
     */
    public void setComment(String comment)
        {
        this.comment = comment;
        }
}
//___EOF___
