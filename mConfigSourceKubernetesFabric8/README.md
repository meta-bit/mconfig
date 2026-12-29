# mConfigSourceKubernetesFabric8

mConfig module for Kubernetes API (ConfigMaps/Secrets) and filesystem lookups using the **Fabric8 Kubernetes Client**.

## Overview

`mConfigSourceKubernetesFabric8` provides a robust implementation of the Kubernetes configuration source using the well-known Fabric8 client library. This is a "heavy" alternative to the zero-dependency `mConfigSourceKubernetes` module.

This module is ideal for:
- Environments where the Fabric8 client is already in use.
- Complex Kubernetes setups where advanced client features are needed.

## Key Features

- **Fabric8 Client**: Leverages a mature and feature-rich Kubernetes client.
- **ConfigMap & Secret Support**: Can fetch data from both resource types.
- **Mounted volumes**: ConfigMap volumes (`/etc/config`) and Secret volumes (`/etc/secrets/<config>/<key>`), at
  `SESSION` scope since 0.9.0; the same as the JDK-client module (see its README and `mConfigSourceMountedSecrets`).
  In a mounted ConfigMap only keys named like a configuration file (`network.properties`) are read; a plain key such
  as `log_level` is not read, and reported since 0.9.2 (WARNING and `IGNORED` event `MOUNTED_KEY_IGNORED`). Through
  the API, plain keys become entries.
- **Value size**: `KUBERNETES_MAX_VALUE_SIZE` (before 0.9.0 `KUBERNETES_MAX_KEY_SIZE`), default and ceiling 1 MiB,
  lowering only. The Fabric8 client reads the whole API response before mConfig sees it, so here the check comes
  after reading; the JDK-client module also bounds the response.
- **Live Updates**: Supports change detection via Kubernetes Watches.

## Configuration

> Where these files go, with examples, and how they differ from `mconfig.properties`:
> [1.6 Configuring mConfig and its modules](../documentation/src/site/markdown/configuring-mconfig.md).

To use this module, you must explicitly include it in your dependencies, as it is not the default Kubernetes source.

### Bootstrap configuration and settings

The module reads its settings from the bootstrap configuration `kubernetes` (renamable with
`KUBERNETES_BOOTSTRAP_CONFIG_NAME`), with the same keys, defaults and scopes as `mConfigSourceKubernetes` (its README
has the table): `apiEndpoint`, `namespace`, `configDirs`, `secretsDirs` (comma-separated), `serviceAccount/tokenPath`,
`serviceAccount/namespacePath`, `serviceAccount/caCertPath`, `allowInsecureTransport`, and since 0.9.2 `readOwnPod`
and `podName`. The module bundles the schema with the defaults (since 0.9.0). Environment variable form with
`mconfigsourceenvvar`: `<APP>_KUBERNETES_APIENDPOINT`.

**Facts** (since 0.9.2): as `mConfigSourceKubernetes` (its README has the details): the namespace as `tenant`
always; with `readOwnPod=true`, `role`, `node` and `host` from the own pod (`STABLE` for StatefulSet pods), which
needs RBAC `get` on pods.

mConfig settings (features): `KUBERNETES_BYPASS_TEST`, `KUBERNETES_BOOTSTRAP_CONFIG_NAME`, `KUBERNETES_MAX_VALUE_SIZE`
(lowering only, 1 MiB ceiling) and `KUBERNETES_TRUST_ALL_CERTIFICATES` (code only). The former settings
`KUBERNETES_API_ENDPOINT`, `KUBERNETES_NAMESPACE`, `KUBERNETES_SA_TOKEN_PATH`, `KUBERNETES_SA_NAMESPACE_PATH`,
`KUBERNETES_SA_CA_CERT_PATH`, `KUBERNETES_CONFIG_DIR_PATHS`, `KUBERNETES_SECRETS_DIR_PATHS` and
`KUBERNETES_ALLOW_INSECURE_TRANSPORT` are removed since 0.9.0; use the keys. The module runs in a pod (standard
ServiceAccount token present) or with `KUBERNETES_BYPASS_TEST`.

The client is configured from these settings only. Fabric8's own auto-configuration (kubeconfig file,
`KUBERNETES_*` environment variables, `kubernetes.*` system properties) is not used, since it could send
the ServiceAccount token to an endpoint nobody configured for this module (changed in 0.8.16).
The token file is read at every request (projected tokens rotate). It is sent only over `https`;
`allowInsecureTransport=true` permits `http` (development and tests only, e.g. an http mock server);
certificates of `https` endpoints are still checked. To accept any server certificate when no CA certificate
file is present, e.g. for an https mock server with a self-signed certificate, set `TRUST_ALL_CERTIFICATES`
in code (tests only; the module logs a WARNING).

In test mode the module stays inactive unless `KUBERNETES_BYPASS_TEST` is set.

**One Kubernetes module only** (since 0.9.0): this module (module ID `source-kubernetes-fabric8`, storage
`kubernetes-fabric8`) and `mConfigSourceKubernetes` (module ID `source-kubernetes`, storage `kubernetes`) share the
capability `kubernetes` and the feature prefix `KUBERNETES_`. With both on the class path, mConfig uses neither,
logs a WARNING and records a `SOURCE_UNAVAILABLE` event. Remove one, or set
`DISABLED_MODULE_IDS=source-kubernetes` to use this one. Storage IDs do not resolve the conflict.

## Usage

When using this module, ensure you are using the correct `ConfigStorage` ID or name if multiple Kubernetes sources are present.

### Resource Handles

Handle format:
- `[namespace/]configmap/name`
- `[namespace/]secret/name`

### Reading ConfigMaps and Secrets

As `mConfigSourceKubernetes` (since 0.9.0; checked by an agreement test that reads one API response through both
modules): in a ConfigMap, a key whose extension a structured format on the class path claims (`.yaml`, `.json`,
`.properties`, …) is parsed with that format, its entries becoming keys of the configuration; any other key is one
text entry; `binaryData` keys are binary entries. A Secret's keys are never parsed: each is one secret entry. Before
0.9.0 this module dropped `binaryData` and kept format-extension keys as one string.
