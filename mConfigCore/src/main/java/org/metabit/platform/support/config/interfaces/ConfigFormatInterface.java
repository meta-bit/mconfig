package org.metabit.platform.support.config.interfaces;


/**
 * <p>ConfigFormatInterface interface.</p>
 *
 * 
 * @version $Id: $Id
 */
public interface ConfigFormatInterface
{
 /**
  * <p>getFormatID.</p>
  *
  * @return a {@link java.lang.String} object
  */
 String getFormatID();

 /**
  * <p>testComponent.</p>
  *
  * @param configFactorySettings the factory's settings
  * @param logger a {@link org.metabit.platform.support.config.interfaces.ConfigLoggingInterface} object
  * @return a boolean
  */
 boolean testComponent(FactorySettings configFactorySettings, ConfigLoggingInterface logger);

 /**
  * initialize the component with full context.
  * @param ctx the context
  */
 default void initialize(ConfigFactoryContext ctx) {}

 /**
  * the URI fragment that points at an entry inside data of this format, for {@code ConfigEntry.getURI()}.
  * <p>
  * Tree-shaped formats (JSON, YAML, TOML) return a JSON Pointer
  * ({@link org.metabit.platform.support.config.spi.UriFragments#jsonPointer(String)}); formats without a
  * standard way to point at an entry return null. The fragment is returned unencoded; the location encodes it.
  *
  * @param fullKey the entry's key
  * @return the fragment, or null for none
  * @since 0.9.0
  */
 default String fragmentFor(String fullKey) { return null; }
}
//___EOF___
