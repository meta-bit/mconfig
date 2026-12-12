package org.metabit.platform.support.config.impl.format.json.jackson;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeType;
import tools.jackson.databind.node.ObjectNode;
import org.metabit.platform.support.config.*;
import org.metabit.platform.support.config.interfaces.FactorySettings;
import org.metabit.platform.support.config.spi.ConfigEntryMetadata;
import org.metabit.platform.support.config.spi.GenericConfigEntryLeaf;
import org.metabit.platform.support.config.interfaces.ConfigEntrySpecification;
import org.metabit.platform.support.config.interfaces.ConfigLayerInterface;
import org.metabit.platform.support.config.interfaces.ConfigLoggingInterface;
import org.metabit.platform.support.config.interfaces.ConfigStorageLocation;

import java.util.Iterator;

/**
 * rephrase:
 * JSONJacksonConfigLayer represents a configuration layer backed by JSON data
 * processed with the Jackson library. It implements the ConfigLayerInterface,
 * providing methods to interact with configuration entries in a hierarchical
 * JSON structure.
 */
public class JSONJacksonConfigLayer implements ConfigLayerInterface
{

    private final FactorySettings  settings;
    private final ConfigLoggingInterface logger;
    private final JsonNode               jsonTreeRoot;
    private final JsonNodeType           treeRootType;
    private final ConfigStorageLocation source;

    /** @param configLocation the layer's own location, made by the storage; reported as is */
    public JSONJacksonConfigLayer(FactorySettings settings, ConfigLoggingInterface logger, ConfigStorageLocation configLocation, JsonNode rootNode)
        {
        this.settings = settings;
        this.logger = logger;
        this.source = configLocation;
        this.jsonTreeRoot = rootNode;
        this.treeRootType = rootNode.getNodeType();
        }



    @Override
    public boolean isEmpty()
        { return jsonTreeRoot.isEmpty(); }

    @Override
    public ConfigScope getScope()
        { return source.getScope(); }

    @Override
    public ConfigStorageLocation getLocation()
        { return source; }


    public JsonNode getRootNode()
        { return jsonTreeRoot; }


    @Override
    public boolean isWriteable()
        {
        return jsonTreeRoot.isObject();
        }

    @Override
    public void writeEntry(ConfigEntry configEntry)
            throws ConfigCheckedException
        {
        if (!isWriteable())
            {
            throw new ConfigCheckedException(ConfigCheckedException.ConfigExceptionReason.INVALID_USE);
            }

        ObjectNode root = (ObjectNode) jsonTreeRoot;
        String fullKey = configEntry.getKey();
        String[] nodes = fullKey.split("/");
        
        ObjectNode current = root;
        for (int i = 0; i < nodes.length - 1; i++)
            {
            String node = nodes[i];
            JsonNode next = current.get(node);
            if (next == null || !next.isObject())
                {
                next = current.putObject(node);
                }
            current = (ObjectNode) next;
            }
        
        String leafKey = nodes[nodes.length - 1];
        writeTypedValue(current, leafKey, configEntry);
        }

    private void writeTypedValue(ObjectNode node, String key, ConfigEntry entry) throws ConfigCheckedException
        {
        switch (entry.getType())
            {
            case BOOLEAN:
                node.put(key, entry.getValueAsBoolean());
                break;
            case NUMBER:
                try
                    {
                    node.put(key, entry.getValueAsBigDecimal());
                    }
                catch (Exception eb)
                    {
                    try
                        {
                        node.put(key, entry.getValueAsBigInteger());
                        }
                    catch (Exception eb2)
                        {
                        try
                            {
                            node.put(key, entry.getValueAsInteger());
                            }
                        catch (Exception e)
                            {
                            try
                                {
                                node.put(key, entry.getValueAsLong());
                                }
                            catch (Exception e1)
                                {
                                try
                                    {
                                    node.put(key, entry.getValueAsDouble());
                                    }
                                catch (Exception e2)
                                    {
                                    node.put(key, entry.getValueAsString());
                                    }
                                }
                            }
                        }
                    }
                break;
            case BYTES:
                node.put(key, entry.getValueAsBytes());
                break;
            case MULTIPLE_STRINGS:
                try
                    {
                    ArrayNode arrayNode = node.putArray(key);
                    for (String s : entry.getValueAsStringList())
                        {
                        arrayNode.add(s);
                        }
                    }
                catch (Exception e)
                    {
                    node.put(key, entry.getValueAsString());
                    }
                break;
            case STRING:
            default:
                node.put(key, entry.getValueAsString());
                break;
            }
        }

    @Override
    public int flush()
            throws ConfigCheckedException
        {
        ((JSONwithJacksonFormat)source.getStorageFormat()).writeFile(this);
        return 1;
        }


    @Override
    public int compareTo(ConfigLayerInterface configLayerInterface)
        {
        return 0;
        }

    @Override
    public Iterator<String> tryToGetKeyIterator()
        {
        if (jsonTreeRoot.isObject())
            {
            java.util.List<String> keys = new java.util.ArrayList<>();
            collectKeys(jsonTreeRoot, "", keys);
            return keys.iterator();
            }
        return null;
        }

    private void collectKeys(JsonNode node, String prefix, java.util.List<String> keys)
        {
        if (node.isObject())
            {
            Iterator<java.util.Map.Entry<String, JsonNode>> fields = node.properties().iterator();
            while (fields.hasNext())
                {
                java.util.Map.Entry<String, JsonNode> entry = fields.next();
                String key = entry.getKey();
                String fullKey = prefix.isEmpty() ? key : prefix + "/" + key;
                JsonNode value = entry.getValue();
                if (value.isObject())
                    {
                    collectKeys(value, fullKey, keys);
                    }
                else if (isReadableLeaf(value))
                    {
                    keys.add(fullKey); // only what getEntry() reads: listing and reading agree (MLIB-160)
                    }
                }
            }
        }

    @Override
    public ConfigEntry getEntry(final String hierarchicalKeyPath)
        {
        JsonNode current = navigateToJsonNode(hierarchicalKeyPath);
        if (current == null)
            {
            return null;
            }

        ConfigEntryMetadata meta = ConfigEntryMetadata.ofLayer(this);
        return jacksonJsonNodeToConfigEntry(hierarchicalKeyPath, current, meta);
        }

    @Override
    public ConfigEntry getEntry(String hierarchicalKeyPath, ConfigEntrySpecification specification)
        {
        JsonNode current = navigateToJsonNode(hierarchicalKeyPath);
        if (current == null)
            {
            return null;
            }

        ConfigEntryMetadata meta = ConfigEntryMetadata.ofLayer(this);
        if (specification != null)
            {
            meta.setSpecification(specification);
            }
        return jacksonJsonNodeToConfigEntry(hierarchicalKeyPath, current, meta);
        }

    private JsonNode navigateToJsonNode(String hierarchicalKeyPath)
        {
        String[] nodes = hierarchicalKeyPath.split("/");
        JsonNode current = jsonTreeRoot;
        for (String node : nodes)
            {
            current = current.get(node);
            if (current == null)
                {
                return null;
                }
            }

        if (current.isMissingNode() || current.isNull())
            {
            return null;
            }
        return current;
        }


    //! how to get "source" from "location"?
    // write down for dev notes.
    //! don't we need the scheme, in case?
    ConfigEntry jacksonJsonNodeToConfigEntry(final String leafKey, final JsonNode jsonNode, ConfigEntryMetadata meta)
        {
        switch (jsonNode.getNodeType())
            {
            case STRING:
                if (meta.getSpecification() != null && meta.getSpecification().getType() == ConfigEntryType.BYTES)
                    {
                    try
                        {
                        byte[] decoded = java.util.Base64.getDecoder().decode(jsonNode.asString());
                        return new GenericConfigEntryLeaf(leafKey, decoded, ConfigEntryType.BYTES, meta);
                        }
                    catch (IllegalArgumentException e)
                        {
                        // fall back to string if not valid base64
                        }
                    }
                return new GenericConfigEntryLeaf(leafKey, jsonNode.asString(), ConfigEntryType.STRING, meta);
            case NUMBER:
                if (jsonNode.isInt())
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.intValue(), ConfigEntryType.NUMBER, meta);
                    }
                else if (jsonNode.isLong())
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.longValue(), ConfigEntryType.NUMBER, meta);
                    }
                else if (jsonNode.isFloatingPointNumber())
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.doubleValue(), ConfigEntryType.NUMBER, meta);
                    }
                else if (jsonNode.isBigInteger())
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.bigIntegerValue(), ConfigEntryType.NUMBER, meta);
                    }
                else if (jsonNode.isBigDecimal())
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.decimalValue(), ConfigEntryType.NUMBER, meta);
                    }
                return new GenericConfigEntryLeaf(leafKey, jsonNode.numberValue(), ConfigEntryType.NUMBER, meta);
            case BOOLEAN:
                return new GenericConfigEntryLeaf(leafKey, jsonNode.booleanValue(), ConfigEntryType.BOOLEAN, meta);
            case BINARY:
                try
                    {
                    return new GenericConfigEntryLeaf(leafKey, jsonNode.binaryValue(), ConfigEntryType.BYTES, meta);
                    }
                catch (Exception e)
                    {
                    return null;
                    }
            case ARRAY:
                // an array of scalars is one list entry (MULTIPLE_STRINGS), each element in its text form (MLIB-160:
                // before 0.9.0 it was listed but not readable); an array holding objects or arrays stays unreadable
                if (!isScalarArray(jsonNode))
                    { return null; }
                java.util.List<String> elements = new java.util.ArrayList<>(jsonNode.size());
                for (JsonNode element : jsonNode)
                    { elements.add(element.asString()); }
                return new GenericConfigEntryLeaf(leafKey, java.util.Collections.unmodifiableList(elements), ConfigEntryType.MULTIPLE_STRINGS, meta);
            default:
                // Returning null for non-leaf nodes for now instead of throwing an exception.
                // This allows the cursor to skip over branches when iterating for leaf values.
                return null;
            }
        }

    /** a value getEntry() turns into an entry: a scalar, or an array of scalars. */
    static boolean isReadableLeaf(JsonNode node)
        {
        if (node == null || node.isNull() || node.isMissingNode() || node.isObject())
            { return false; }
        return !node.isArray() || isScalarArray(node);
        }

    /** an array whose elements are all scalars (no objects, arrays or nulls); an empty array counts. */
    static boolean isScalarArray(JsonNode node)
        {
        for (JsonNode element : node)
            {
            if (element == null || element.isContainer() || element.isNull() || element.isMissingNode())
                { return false; }
            }
        return true;
        }
}
