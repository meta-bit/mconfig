package org.metabit.platform.support.config;

import org.metabit.platform.support.config.interfaces.SecretValue;

import java.util.*;

/**
 * the description of one storage instance: which provider, which parameters (address, region, credentials, ...).
 * Paths, secret names and scopes are not part of it; they belong to the location ({@link SourceSpec}), so two
 * paths on one Vault server are one instance with two locations.
 * <p>
 * Usually produced by a module's typed builder (e.g. {@code VaultSource.at(address).token(secret)}); the parameter
 * keys are that module's bootstrap-configuration keys. Immutable.
 * <p>
 * <b>Sharing:</b> specs without an instance name describe the same instance if provider ID and all parameters are
 * equal, credentials included. Specs with an instance name describe the same instance if the names are equal;
 * differing parameters under one name make {@code build()} fail.
 * <p>
 * Values are String, Number, Boolean, a List of these, or {@link SecretValue}. Credentials must be
 * {@link SecretValue}; {@link #toString()} shows {@code [REDACTED]} for them, and {@link #equals(Object)} compares them
 * in constant time. The factory erases them when it closes.
 * <p>
 * API stability: <b>evolving</b>.
 *
 * @since 0.9.0
 */
public final class StorageInstanceSpec
{
    private final String              providerID;
    private final String              instanceName; // null: unnamed
    private final Map<String, Object> parameters;   // unmodifiable, sorted by key

    private StorageInstanceSpec(Builder b)
        {
        this.providerID = b.providerID;
        this.instanceName = b.instanceName;
        this.parameters = Collections.unmodifiableMap(new TreeMap<>(b.parameters));
        }

    /**
     * @param providerID the storage ID of the provider ({@code vault}, {@code files}, ...)
     * @return a builder
     */
    public static Builder builder(String providerID) { return new Builder(providerID); }

    /** @return the provider's storage ID */
    public String getProviderID() { return providerID; }

    /** @return the instance name; empty if unnamed */
    public Optional<String> getInstanceName() { return Optional.ofNullable(instanceName); }

    /** @return the parameters, sorted by key; unmodifiable */
    public Map<String, Object> getParameters() { return parameters; }

    /**
     * @param key a parameter key
     * @return its value; null if absent
     */
    public Object getParameter(String key) { return parameters.get(key); }

    @Override
    public boolean equals(Object o) { return (o instanceof StorageInstanceSpec) && sameAs((StorageInstanceSpec) o); }

    private boolean sameAs(StorageInstanceSpec other)
        {
        if (!providerID.equals(other.providerID) || !Objects.equals(instanceName, other.instanceName))
            { return false; }
        if (!parameters.keySet().equals(other.parameters.keySet()))
            { return false; }
        boolean same = true;
        for (Map.Entry<String, Object> e : parameters.entrySet()) // no early exit: constant time over the values
            { same &= valueEquals(e.getValue(), other.parameters.get(e.getKey())); }
        return same;
        }

    /** hash over provider, name and keys only; credentials do not go into it. */
    @Override
    public int hashCode() { return Objects.hash(providerID, instanceName, parameters.keySet()); }

    /** @return provider, name and parameters; credentials as {@code [REDACTED]} */
    @Override
    public String toString()
        {
        StringBuilder sb = new StringBuilder(providerID);
        if (instanceName != null)
            { sb.append(" \"").append(instanceName).append('"'); }
        sb.append(" {");
        String sep = "";
        for (Map.Entry<String, Object> e : parameters.entrySet())
            {
            sb.append(sep).append(e.getKey()).append('=').append((e.getValue() instanceof SecretValue) ? "[REDACTED]" : e.getValue());
            sep = ", ";
            }
        return sb.append('}').toString();
        }

    private static boolean valueEquals(Object a, Object b)
        {
        if ((a instanceof SecretValue) && (b instanceof SecretValue))
            { return java.security.MessageDigest.isEqual(((SecretValue) a).getValue(), ((SecretValue) b).getValue()); }
        return Objects.equals(a, b);
        }

    /** builder; module builders use it to produce their specs. */
    public static final class Builder
    {
        private final String              providerID;
        private       String              instanceName;
        private final Map<String, Object> parameters = new HashMap<>();

        private Builder(String providerID)
            {
            if ((providerID == null) || providerID.isEmpty())
                { throw new IllegalArgumentException("provider ID missing"); }
            this.providerID = providerID;
            }

        /**
         * @param name an instance name: specs with the same name share one instance
         * @return this builder
         */
        public Builder name(String name) { this.instanceName = name; return this; }

        /**
         * @param key   a bootstrap-configuration key of the provider's module
         * @param value String, Number, Boolean, a List of these, or SecretValue (required for credentials)
         * @return this builder
         * @throws IllegalArgumentException for other value types
         */
        public Builder parameter(String key, Object value)
            {
            checkValue(key, value);
            parameters.put(key, (value instanceof List) ? Collections.unmodifiableList(new ArrayList<>((List<?>) value)) : value);
            return this;
            }

        /** @return the spec */
        public StorageInstanceSpec build() { return new StorageInstanceSpec(this); }

        private static void checkValue(String key, Object value)
            {
            if ((value instanceof String) || (value instanceof Number) || (value instanceof Boolean) || (value instanceof SecretValue))
                { return; }
            if (value instanceof List)
                {
                for (Object o : (List<?>) value)
                    {
                    if (!((o instanceof String) || (o instanceof Number) || (o instanceof Boolean)))
                        { throw new IllegalArgumentException("parameter "+key+": list elements must be String, Number or Boolean"); }
                    }
                return;
                }
            throw new IllegalArgumentException("parameter "+key+": unsupported value type "+((value == null) ? "null" : value.getClass().getName()));
            }
    }
}
//___EOF___
