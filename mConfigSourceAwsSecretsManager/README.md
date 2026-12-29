# mConfigSourceAwsSecretsManager

<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceAwsSecretsManager",
  "description": "mConfig module providing an AWS Secrets Manager storage for mConfig (a storage, `ConfigStorageProvider`). Supports regional secret retrieval and polling.",
  "programmingLanguage": {
    "@type": "ComputerLanguage",
    "name": "Java",
    "url": "https://www.java.com"
  },
  "isPartOf": {
    "@type": "SoftwareApplication",
    "name": "mConfig",
    "url": "https://github.com/meta-bit/mconfig"
  },
  "keywords": "aws-secrets-manager, cloud-config, secrets-management"
}
</script>
-->

This module provides an AWS Secrets Manager storage for mConfig (a storage, `ConfigStorageProvider`). It is opt-in: neither `mconfigbasic` nor `mconfigstandard` contains it.

## Module Footprint
- **Jar Size**: ~22 KB (Storage logic only)
- **Effective Code Size (with dependencies)**: ~8.37 MB
    - *AWS SDK Secrets Manager (~8.3 MB)*: SDK for Secrets Manager.
    - *Reactive Streams (~0.02 MB)*: Required by AWS SDK.
    - *EventStream (~0.05 MB)*: Required by AWS SDK.

## Configuration

> Where these files go, with examples, and how they differ from `mconfig.properties`:
> [1.6 Configuring mConfig and its modules](../documentation/src/site/markdown/configuring-mconfig.md).

The module reads its settings from the application's configuration named `aws` (changeable with `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME`). It is an ordinary mConfig configuration of the application, resolved through the usual layers and storages within the scopes the module reads (PRODUCT, HOST, USER, APPLICATION): bundled defaults (`src/main/resources/.config/<company>/<application>/aws.properties`), host- or user-wide files, other storages, and values the application stores there itself for later starts. It is *not* read from mConfig's internal `.config/metabit/mConfig/` namespace. Settings are read once, when the factory is built.
These keys are read from this configuration only, never from `mconfig.properties`, which holds mConfig settings.

### Feature Settings

| Key                                 | Type    | Default | Description                                                  |
|-------------------------------------|---------|---------|--------------------------------------------------------------|
| `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME` | STRING  | `aws`   | The configuration handle used to bootstrap AWS settings.     |
| `AWS_SECRETS_BYPASS_TEST`           | BOOLEAN | `false` | If true, allows AWS source to be active even in `TEST_MODE`. |

Before 0.9.0 these were named `AWS_BOOTSTRAP_CONFIG_NAME` and `AWS_BYPASS_TEST`; the old names no longer work.
Module ID `source-aws`; capability and storage
ID `aws-secrets` (feature prefix `AWS_SECRETS_`); `DISABLED_MODULE_IDS=source-aws` switches the module off.

### Direct Property Mapping

The AWS storage can be configured directly via the configuration handle (defined by `AWS_SECRETS_BOOTSTRAP_CONFIG_NAME`):

| Key              | Type    | Default  | Description                                                                                                |
|------------------|---------|----------|------------------------------------------------------------------------------------------------------------|
| `region`         | STRING  | -        | The AWS region to use (e.g., `us-east-1`). If not provided, the default AWS region provider chain is used. |
| `pollIntervalMs` | INTEGER | `300000` | Polling interval in ms to check for updates (0 to disable).                                                |
| `publishFacts`   | BOOLEAN | `false`  | Read the EC2 instance metadata service once at start and publish facts (since 0.9.2; see below).           |
| `metadataTimeoutMs` | INTEGER | `1000` | Connect and read timeout for the instance metadata service.                                               |

**Facts** (since 0.9.2, documentation 2.7): with `publishFacts=true` the module asks the EC2 instance metadata service
(IMDSv2, through the SDK's IMDS client) once at start and publishes `instance` (the instance ID, `EPHEMERAL`), `zone`
(the availability zone) and `region` (both `STABLE`), for example for ZooKeeper's `zones/<zone>` nodes. It is off by
default, since off EC2 the start then waits up to `metadataTimeoutMs`; a failure (not on EC2, IMDS disabled, a hop
limit of 1 in a container) gives a WARNING and no facts. The endpoint is the SDK's, so
`AWS_EC2_METADATA_SERVICE_ENDPOINT` changes it. Values asserted in code (`setFact`) win.

## Precedence and Scope

mConfig uses a **10-tier hierarchy** to resolve configuration values. Sources of this module default to the `CLOUD` scope; `AwsSource....scope(...)` places one in another scope. A source the application registers at `POLICY` scope fails in productive mode unless `ALLOW_APPLICATION_POLICY_LOCATIONS` is set in code (see Config Features, "POLICY locations registered by the application").

1. **Scope Priority**: A value in a higher scope (e.g., `POLICY`) will always override a value in a lower scope (e.g., `CLOUD` or `USER`).
2. **Storage Priority**: within one scope, the [storage categories](../documentation/src/site/markdown/how-it-works.md#default-scope-and-source-hierarchy)
   decide (since 0.9.0). AWS Secrets Manager is a `SECRET_STORE_SHARED` storage: it ranks above deployment
   configuration (environment variables, Kubernetes), local files and bundled defaults in the same scope, below
   in-memory values and local secret stores. `STORAGE_TYPE_PRIORITIES`, if set, ranks before the categories.

## Usage

Add the module as a dependency to your project. mConfig will automatically discover the AWS Secrets Manager storage via JPMS or `ServiceLoader`.

To activate AWS-based configuration for your application, you can:
1.  Configure the AWS connection (e.g., `region`) in the bootstrap configuration `aws`, e.g. an `aws.properties` next to
    your other configuration files (see [Configuration](#configuration)). `mconfig.properties` holds mConfig settings
    only, not these keys.
2.  Add AWS sources in code with `AwsSource` and `ConfigFactoryBuilder.addSource()` (below).

In code, add a source with `AwsSource` (since 0.9.0; it replaces `AwsSecretsManagerConfigSource.builder()`):

```java
builder.addSource(AwsSource.inRegion("eu-central-1").secret("myapp/db").build());
builder.addSource(AwsSource.configured().secret("shared/api").scope(ConfigScope.ORGANIZATION).build());
```

`configured()` takes the region from the bootstrap configuration, or the SDK's default region chain if `region` is
not set there (before 0.9.0, a missing `region` stopped the storage from starting). Credentials always come from
the AWS SDK's default credential chain. Sources in one region share one client.

mConfig sets no default region, as AWS recommends none. The SDK's chain ends with a query of the EC2 instance
metadata service, which outside AWS only gives up after a timeout, delaying the factory start by seconds; if it finds
no region either, the storage stays inactive (WARNING, `SOURCE_UNAVAILABLE` event). To avoid both outside AWS, set
the region: `region` in `aws.properties`, `AwsSource.inRegion(…)`, or the SDK's own `AWS_REGION` / `aws.region`.

A secret that cannot be read (no access, network failure, client failed to start) is logged as a WARNING
and recorded as a config event of kind `SOURCE_UNAVAILABLE` naming the location. Lower-precedence
sources may then supply the values; the event makes that visible. A secret that does not exist is not a
failure.

Example `aws.properties`:
```properties
# Configure AWS region
region=us-east-1
# global default. europe e.g. would be eu-central-1
```

For detailed information on how mConfig resolves values across different storages and scopes, refer to the [mConfig Core documentation](../documentation/src/site/markdown/priorities-and-hierarchies.md).

## Security and Memory Safety

This module provides high-level security for cloud-based secrets and follows strict **Memory Safety** principles:

- **Byte Array Storage**: Retrieved secrets are decoded and stored internally as `byte[]` rather than `String` to prevent sensitive data from being interned in the JVM heap.
- **Explicit Wiping**: The module implements the `erase()` lifecycle. When the configuration is closed, all internal buffers holding secrets are zero-filled.
- **Secret shapes**: a `SecretString` holding a flat JSON object (`{"username": "app", "password": "…", "port": 5432}`) gives one key per member. Anything else is taken whole under the key `value`: plain text, `SecretBinary` (bytes unchanged), a JSON object with nested objects or arrays, and text that is not valid JSON (since 0.9.0; before, nested members were flattened into one level and a broken object kept the members parsed before the error).
- **Typed access**: every key of a secret is secret, also `port` or `host`; read them with `getSecret()`. Typed getters (`getInteger()`, …) refuse secret entries.
- **Fewer Strings**: values go into byte arrays directly; the SDK response and the JSON parser still hold `String` copies, so this reduces, not removes, the exposure in memory.
- **Redaction**: AWS-sourced entries are automatically flagged as secrets, ensuring they are redacted in logs and `toString()` outputs.

## Testing and Test Mode

By default, the AWS Secrets Manager source is **disabled** when `ConfigFeature.TEST_MODE` is set to `true`, also for sources added with `AwsSource` and `addSource()`. This prevents unit tests from accidentally connecting to real AWS services, which can cause slow timeouts or unintended side effects.

### Using Mocks in Tests

To use AWS Secrets Manager in a test environment (e.g., with LocalStack or a local fake), you must:

1.  Enable test mode: `builder.setFeature(ConfigFeature.TEST_MODE, true)`
2.  Bypass the test safety check: `builder.setFeature(AwsFeatures.BYPASS_TEST, true)`
3.  Give a region (`AwsSource.inRegion(…)`, the key `region` in `aws.properties`, or the SDK's `aws.region`), and point the SDK
    at the fake with its standard endpoint override (system property `aws.endpointUrl` or variable `AWS_ENDPOINT_URL`), with
    dummy credentials (`aws.accessKeyId`, `aws.secretAccessKey`). Without a region, the SDK's region chain may query the EC2
    metadata service, which takes a while outside AWS. The module's own `AwsSecretReadTest` does this with an in-process fake.

```java
ConfigFactory factory = ConfigFactoryBuilder.create("metabit", "testApp")
    .setFeature(ConfigFeature.TEST_MODE, true)
    .setFeature(AwsFeatures.BYPASS_TEST, true)
    .build();
```

## License

This module is licensed under the Apache License, Version 2.0 (see `LICENSE`). It depends on mConfig core, which has its own license (`mConfigCore/LICENSE.md`).
