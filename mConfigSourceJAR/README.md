<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceJAR",
  "description": "mConfig module for accessing JAR/classpath resource contents. Provides default and pre-set configurations from within packaged applications.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "runtimePlatform": "Cross-platform",
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "jar-resources, classpath-config, defaults-provider"
}
</script>
-->

This mConfig module reads the configuration files a program ships on its class path: its bundled defaults, at
`PRODUCT` scope, read-only (storage ID `JAR`). It also finds the application's schemas next to them.

## Where the files go
Put them into the resources of your build (`src/main/resources/`), at one of three levels, most specific first:

1. `.config/<company>/<app>/[<subPath>/]<config>.<ext>`: recommended
2. `.config/<app>/[<subPath>/]<config>.<ext>`
3. `.config/<config>.<ext>`: shared by every JAR on the class path; avoid in libraries

Each level is read on its own, the most specific ranking highest, so a key missing from a more specific file comes
from a less specific one. The schema goes next to the file: `<config>.mconfig-schema.json`.

The levels are class path paths: at each path the class loader supplies the first file on the class path, from
whichever JAR or class folder comes first. The storage runs when this module itself is loaded from a JAR (the usual
case; also WAR/EAR archives, application server archives and executable Spring Boot JARs), otherwise only in test
mode.

## Setting
`JAR_SHARED_LEVEL_APPLICATION_ONLY` (`JarFeatures.SHARED_LEVEL_APPLICATION_ONLY`, since 0.9.2; default false, planned
true from 0.9.10): the shared level `.config/` is read only from the application's own class path entry (the JAR
started, a Spring Boot JAR's `BOOT-INF/classes`, the main class's JAR or class folder). Files there in dependency JARs
are ignored with a WARNING; while the setting is off, a WARNING names such a file when it is read. Where the
application's entry cannot be identified (servlet containers, plugin hosts), the level then supplies nothing; a fat
JAR is one entry, dependencies included.

Details: the documentation, "How it works", section "Bundled defaults on the class path", and "Config Features".

## accessing external JARs
@PLANNED planned feature; may allow writing.
