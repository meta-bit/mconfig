# mConfigBasicBinary

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigBasicBinary",
  "description": "Batteries-included base distribution of mConfig. Shaded JAR containing the core API, schema validation, secrets handling, and standard sources (JAR, Filesystem, EnvVar).",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "runtimePlatform": "Java 9+",
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "shaded-jar, batteries-included, mconfig-core"
}
</script>
-->

mConfigBasicBinary is the "batteries-included" base distribution of mConfig packaged as a
single, (signed), shaded JAR. It bundles the core API plus the most common sources
and formats. It is meant for the **class path**, for setups where JPMS is not available or not wanted; it
ships no `module-info.class`. On the module path, use the individual modules (`mconfigbasic`).

## What it includes

- `mConfigCore` (core API)
- `mConfigSchema` (schema validation and defaults)
- `mConfigSecrets` (secret handling)
- `mConfigUtil` (utility helpers)
- `mConfigSourceJAR` (read config from classpath/JAR resources)
- `mConfigSourceFilesystem` (OS-aware filesystem locations)
- `mConfigSourceEnvVar` (environment variable source)
- `mConfigFormatJavaProperties` (Java properties format)

## When to use

Choose mConfigBasicBinary if you want a single artifact with a stable, signed payload
that "just works" out of the box, especially in enterprise or air-gapped
environments where dependency transparency is less important than ease of
deployment.

mConfigBasicBinary merges the `META-INF/services` files of the modules it contains. If you add further
mConfig modules or other libraries and pack your application into one JAR, that packaging must merge
these files as well; see
[Packaging as a single JAR](../documentation/src/site/markdown/13_getting_started.md#138-packaging-as-a-single-jar).

## How it differs from mConfigBasic

- Packaging: mConfigBasicBinary is a shaded JAR;
  mConfigBasic is a `pom` that aggregates dependencies.
- JPMS: mConfigBasicBinary is for the class path only (since 0.9.0; up to 0.8.x it shipped a
  `module-info.class` that could not resolve on the module path). For JPMS, use mConfigBasic and
  `requires` the individual modules in your `module-info.java`.
- Dependency control: mConfigBasic keeps dependencies visible and swappable;
  mConfigBasicBinary intentionally hides them behind one binary.
- JDK level: like the rest of mConfig (currently JDK 11+).

## Usage

Maven:

```xml
<dependency>
    <groupId>org.metabit.platform.support.config</groupId>
    <artifactId>mconfigbasicbinary</artifactId>
    <version>${mconfig.version}</version>
</dependency>
```

Gradle:

```gradle
implementation 'org.metabit.platform.support.config:mconfigbasicbinary:${mconfig.version}'
```

For more details, see the main project documentation in `documentation/`.
