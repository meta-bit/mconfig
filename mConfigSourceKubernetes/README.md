<!--
<script type="application/ld+json">
{
  "@context": "https://schema.org",
  "@type": "SoftwareSourceCode",
  "name": "mConfigSourceKubernetes",
  "description": "Zero-dependency mConfig module for Kubernetes. Fetches configuration from ConfigMaps and Secrets via API or filesystem, with real-time update support.",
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
  "keywords": "kubernetes, configmap, secrets, zero-dependency, change-detection"
}
</script>
-->

# mConfigSourceKubernetes

mConfig module for Kubernetes API (ConfigMaps/Secrets) and filesystem lookups.

A zero-dependency Kubernetes configuration source for mConfig.

It provides both HTTP(S)-based Direct Application Integration, 
and filesystem-based configuration (CSI) sources.

## Overview

`mConfigSourceKubernetes` provides a lightweight way to fetch configuration 
from Kubernetes `ConfigMap` and `Secret` resources. For zero external dependencies, 
it is leveraging the JDK 11 `HttpClient`for API communication
and the library's internal `JsonStreamParser` for parsing responses.

This module is ideal for:
- Slim containers and microservices.
- Applications where avoiding dependency conflicts (e.g., Jackson versions) is critical.
- Environment with strict JAR size constraints.

## Key Features

- **Zero Dependencies**: Uses only standard JDK 11+ APIs and mConfig core.
- **ConfigMap & Secret Support**: Can fetch data from both resource types.
- **Mounted volumes** (since 0.9.0 at `SESSION` scope, like environment variables: the pod spec is their origin):
  ConfigMap volumes in `/etc/config` are read as configuration files (storage `kubernetes-mounts`); Secret volumes in
  `/etc/secrets` as secret directories, `/etc/secrets/<config>/<key>`, one file per key, every entry secret (storage
  `kubernetes-secret-mounts`, from `mConfigSourceMountedSecrets`; layout, edge cases and size limit in its README).
  Within `SESSION`: Secret volume > environment variable > ConfigMap volume. To let local files win over the mounts,
  add them at `RUNTIME` with `FILES_ADDITIONAL_RUNTIME_DIRECTORIES`.
- **In-Cluster Authentication**: Automatically uses ServiceAccount tokens and cluster CA certificates.
- **Live Updates**: Supports asynchronous change detection using Kubernetes Watches via HTTP streaming.
- **Binary Data Support**: Handles both `data` and `binaryData` fields in Kubernetes resources.
- **dynamic token rotation**: Automatically detects changes to, and reloads ServiceAccount tokens.
- **dynamic secret rotation**: detects and reloads secrets read through the API when they change, and mounted Secret
  volumes when the kubelet rotates them (since 0.9.1).
- **dynamic configmap rotation**: Automatically detects and reloads configmaps when the API server rotates them, or the files are updated atomically.

## Configuration

> Where these files go, with examples, and how they differ from `mconfig.properties`:
> [1.6 Configuring mConfig and its modules](../documentation/src/site/markdown/configuring-mconfig.md).

### Bootstrap configuration `kubernetes`

The module reads its settings from the application's configuration named `kubernetes` (changeable with
`KUBERNETES_BOOTSTRAP_CONFIG_NAME`), e.g. `src/main/resources/.config/<company>/<application>/kubernetes.properties`.
The module bundles the schema of this configuration (since 0.9.0): the defaults and types below apply to every use of
it, also when renamed. Read once, when the factory is built.

| Key                            | Type    | Default                                                   | Description                                                                 |
|--------------------------------|---------|-----------------------------------------------------------|-----------------------------------------------------------------------------|
| `apiEndpoint`                  | STRING  | `https://kubernetes.default.svc`                          | API server URL.                                                             |
| `namespace`                    | STRING  | -                                                         | Namespace for resource handles without one; else the ServiceAccount's, else `default`. |
| `configDirs`                   | STRING  | `/etc/config`                                             | Mounted ConfigMap directories, comma-separated.                             |
| `secretsDirs`                  | STRING  | `/etc/secrets`                                            | Mounted Secret directories, comma-separated.                                |
| `serviceAccount/tokenPath`     | STRING  | `/var/run/secrets/kubernetes.io/serviceaccount/token`     | ServiceAccount token sent to the API server.                                |
| `serviceAccount/namespacePath` | STRING  | `/var/run/secrets/kubernetes.io/serviceaccount/namespace` | ServiceAccount namespace file.                                              |
| `serviceAccount/caCertPath`    | STRING  | `/var/run/secrets/kubernetes.io/serviceaccount/ca.crt`    | CA certificate of the API server.                                           |
| `allowInsecureTransport`       | BOOLEAN | `false`                                                   | Also send the token to an `http` endpoint (mock server, sidecar). Certificates of `https` endpoints are still checked. Development and tests only. |
| `readOwnPod`                   | BOOLEAN | `false`                                                   | Read the own pod once at start for facts (role, node, host stability); see below. Needs RBAC `get` on pods. Since 0.9.2. |
| `podName`                      | STRING  | the host name                                             | The own pod's name for `readOwnPod`, e.g. from the downward API (`metadata.name`). Since 0.9.2. |

**Facts** (since 0.9.2, see documentation 2.7): the module publishes the namespace as the fact `tenant` (when it is
configured or read from the ServiceAccount). With `readOwnPod=true` it reads its own pod once at start and publishes
`role` (label `app.kubernetes.io/name`, else `app`), `node` (`spec.nodeName`) and `host` (the pod name): `STABLE` if a
StatefulSet owns the pod, `EPHEMERAL` otherwise, so shared storages such as ZooKeeper keep per-host nodes for
StatefulSet pods only. The ServiceAccount then needs a Role with `get` on `pods` in its namespace; without it, the
module logs a WARNING naming that and publishes no pod facts. Without `readOwnPod`, the host stays what mConfig
detects (in a pod the pod name, stability `UNKNOWN`). The pod's content is never logged.

For this configuration the module reads the scopes PRODUCT, HOST, USER, APPLICATION, **SESSION and RUNTIME**. This
differs deliberately from the Vault, AWS and ZooKeeper modules, which read only the first four: in a pod, the
environment is set by the pod spec and the kubelet, so SESSION is deployment configuration rather than foreign input,
and RUNTIME carries intentional overrides from code. Neither scope is served by a source that depends on this module,
so there is no circular read. With `mconfigsourceenvvar`, a pod spec sets a key as `<APP>_KUBERNETES_<KEY>`: `/`
becomes `_`, the rest in upper case, e.g. `MYAPP_KUBERNETES_APIENDPOINT`, `MYAPP_KUBERNETES_SERVICEACCOUNT_TOKENPATH`.

**Whether the module runs at all** is decided before any configuration is read: in a pod, i.e. when the standard
token `/var/run/secrets/kubernetes.io/serviceaccount/token` exists, or with `KUBERNETES_BYPASS_TEST`. A different
`serviceAccount/tokenPath` is used for the login once the module runs.

Before 0.9.0 these were mConfig settings (`KUBERNETES_API_ENDPOINT`, `KUBERNETES_NAMESPACE` (Fabric8 only),
`KUBERNETES_CONFIG_DIR_PATHS`, `KUBERNETES_SECRETS_DIR_PATHS`, `KUBERNETES_SA_TOKEN_PATH`, `KUBERNETES_SA_NAMESPACE_PATH`,
`KUBERNETES_SA_CA_CERT_PATH`, `KUBERNETES_ALLOW_INSECURE_TRANSPORT`), also as runtime settings
`MCONFIG_RUNTIME_KUBERNETES_…`, and as keys of that name in `kubernetes.properties`. All are removed; use the keys above.

### mConfig settings (features)

- `ConfigFeature.TEST_MODE`: standard mConfig setting. When `true`, the module stays off, unless `BYPASS_TEST` is set.
- `KubernetesFeatures.BYPASS_TEST` (`KUBERNETES_BYPASS_TEST`): run outside a pod and in test mode (tests with mock servers).
- `KubernetesFeatures.BOOTSTRAP_CONFIG_NAME` (`KUBERNETES_BOOTSTRAP_CONFIG_NAME`, default `kubernetes`): name of the bootstrap configuration.
- `KubernetesFeatures.MAX_VALUE_SIZE` (`KUBERNETES_MAX_VALUE_SIZE`, before 0.9.0 `KUBERNETES_MAX_KEY_SIZE`): largest
  value taken from a ConfigMap or Secret read through the API (default and ceiling 1 MiB). Lowering only: a higher
  value, even from code, is ignored with a WARNING. The API response itself is read with a bound of 3 MiB.
- `KubernetesFeatures.TRUST_ALL_CERTIFICATES` (`KUBERNETES_TRUST_ALL_CERTIFICATES`): if true and no CA certificate file is present, any server certificate is accepted, e.g. for an `https` mock server with a self-signed certificate. **Code only**: never from files, environment variables or the bootstrap configuration. The module logs a WARNING when it is in effect. Tests only (default: `false`).

**One Kubernetes module only** (since 0.9.0): this module (module ID `source-kubernetes`, storage `kubernetes`) and
`mConfigSourceKubernetesFabric8` (module ID `source-kubernetes-fabric8`, storage `kubernetes-fabric8`) share the
capability `kubernetes` and the feature prefix `KUBERNETES_`. With both on the class path, mConfig uses neither,
logs a WARNING and records a `SOURCE_UNAVAILABLE` event. Remove one, or set
`DISABLED_MODULE_IDS=source-kubernetes-fabric8` to use this one (`DISABLED_MODULE_IDS=source-kubernetes` for the
Fabric8 one). Storage IDs do not resolve the conflict.

## Usage

### Resource Handles

When adding a Kubernetes source to your configuration search list, use the following handle format:

- `[namespace/]configmap/name`
- `[namespace/]secret/name`

If the namespace is omitted, the module takes the bootstrap key `namespace`, else the ServiceAccount's namespace (file
`serviceAccount/namespacePath`), else `default`.

### Multi-Key and Format Detection

Kubernetes ConfigMaps and Secrets can contain multiple keys. `mConfigSourceKubernetes` will:
1. Iterate over all keys in the resource.
2. **ConfigMaps:** values are read as the plain text the API serves (`binaryData` as Base64). If a key has an
   extension a structured format on the classpath claims (e.g. `.yaml`, `.json`, `.properties`), its value is
   parsed with that format, and its entries are read as keys of the configuration; include the respective mConfig
   format modules. A key without such an extension, or with one of the raw formats (`.txt`, `.cfg`, `.bin`), stays
   one entry, named as the key. 
   **Secrets** are not parsed: each key stays one secret entry, whatever its extension, since a parsed value would
   lose the secret handling below.
3. For Secrets, it automatically decodes Base64 data directly into `byte[]` buffers and handles binary data, wrapping the result in a `SecretValue` object. This avoids creating intermediate `String` objects in memory for sensitive data.

**Mounted ConfigMap volumes work differently.** The kubelet writes each key as a file, and mConfig reads the mount
directory as a configuration directory: only keys named like a configuration file, with an extension of an installed
format module (`network.properties`, `network.yaml`), are read, as configuration `network`. A plain key such as
`log_level` is not read. Since 0.9.2 mConfig reports it when it adds the mount: a WARNING naming the key, and an
`IGNORED` event with detail code `MOUNTED_KEY_IGNORED` (attribute `resource`: the key's file), once per key. Keys added by a later
ConfigMap update are reported at the next start. Put such values into a file key (`network.properties` holding
`log_level=debug`), or read the ConfigMap through the API (resource handle above), where plain keys become entries.

### Example

```java
ConfigFactory factory = ConfigFactoryBuilder.create("myCompany", "myApp")
    .build();

// The module automatically adds /etc/config and /etc/secrets (or custom paths) to the SESSION scope if they exist.
Configuration config = factory.getConfig("my-service");

// Accessing a value that might be in a ConfigMap
String dbHost = config.getString("db.host");
```

## Security

- **Secret Masking**: Secrets fetched from Kubernetes are handled as `SecretValue` objects, ensuring they are redacted in logs and handled via byte arrays to avoid `String` interning.
- **Memory Safety (Wiping)**: The module implements the `erase()` signal. When the `Configuration` handle is closed, the module zero-fills its internal secret buffers to ensure sensitive data is wiped from memory.
- **TLS Verification**: The module automatically loads the cluster CA certificate to verify the API server's identity. Without a CA certificate file, the JVM's default trust store applies; certificate checks are switched off only with `TRUST_ALL_CERTIFICATES`, which can be set in code only.
- **Token Transport**: The ServiceAccount token is sent only to an `https` API endpoint. For an `http` endpoint the module logs a WARNING and sends requests without the token, unless `ALLOW_INSECURE_TRANSPORT` is set.
- **Token Rotation**: The module monitors the ServiceAccount token file for changes. When Kubernetes rotates the token (e.g., via atomic symlink updates), the module automatically reloads it for subsequent API requests. The token is stored as a byte array and zero-filled when reloaded to minimize its presence in memory.

## Testing and Test Mode

The module interacts with the library's `ConfigFeature.TEST_MODE` to ensure safe behavior during automated tests.

### Behavior in TEST_MODE
When `ConfigFeature.TEST_MODE` is set to `true`, the module stays off entirely unless `KubernetesFeatures.BYPASS_TEST`
is also `true`: no API requests, and no mounted ConfigMap or Secret directories either. This prevents unit tests from
making network requests, or from reading a developer's `/etc/config`.

### Integration Testing with Mock Servers
To test Kubernetes integration outside a cluster (local machine or CI):
1. Set test mode (`builder.setTestMode(true)`) and `KubernetesFeatures.BYPASS_TEST` to `true`.
2. Give the test a bootstrap configuration, e.g. `kubernetes.properties` in a directory passed with
   `setTestConfigPaths(ConfigScope.USER, …)`, or variables with `setTestEnvironment(…)` (needs `mconfigsourceenvvar`):
   - `apiEndpoint` pointing to the mock server;
   - `allowInsecureTransport=true` if the mock server uses `http` and should receive the token;
   - for an `https` mock server with a self-signed certificate, `serviceAccount/caCertPath` pointing to its CA
     certificate, or `KubernetesFeatures.TRUST_ALL_CERTIFICATES` set to `true` in code;
   - `serviceAccount/tokenPath`, `configDirs`, `secretsDirs` pointing into the test's own directories.

Example:
```java
// kubernetes.properties in testDir: apiEndpoint=http://localhost:8080, allowInsecureTransport=true
ConfigFactory factory = ConfigFactoryBuilder.create("test", "app")
    .setTestMode(true)
    .setFeature(KubernetesFeatures.BYPASS_TEST, true)
    .setTestConfigPaths(ConfigScope.USER, List.of(testDir.toString()))
    .build();
```

## Requirements

- JDK 11 or higher (for `java.net.http.HttpClient`).
- A Kubernetes environment with ServiceAccount volume projection.
- Alternatively, a Kubernetes environment with ConfigMap and/or Secret volumes mapped to the expected filesystem paths.

## Recommendations

## Validation and defaults

Use mConfig Schemas to describe the configuration keys and secrets your application is using.
They will automatically validate and set defaults at runtime,  adding a layer of validation and flexibility.
See [mConfigSchema](https://github.com/m-config/mConfigSchema) for more details.

### Reading

To make full use of mConfig providing "live updates", use the mConfig API objects.
If you store configuration values in your application's own data structures, they won't reflect changes.

### Writing

Kubernetes does not allow writing of ConfigMaps and secrets from the pods.

If your code needs to write operative data, local/temporary overrides, etc.,
you can write to the lower-level config scopes for such purposes.

If writeable directories/volumes are available, consider using the 
[mConfigSourceFileSystem](https://github.com/m-config/mConfigSourceFileSystem) module
if not already using it.

The RUNTIME scope goes to memory, is not persisted, but readily available.
(InMemoryLayerStorage is part of the mConfig core.)
