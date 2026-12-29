---
description: "mConfig's security model: what it guards against and what not, which data it treats as outside data, and how far it trusts configuration locations (paths from the environment, POLICY, declared secret directories, systemd ConfigurationDirectory=)."
---
# 2.6 Security Model

The mConfig modules function as a library,
running within the application’s context and process environment.

mConfig operates with the application's inherent access rights
and does not attempt to "guard" secrets from the application itself.
Instead, it delegates the primary security boundary to the underlying
execution environment (e.g., OS, Kubernetes, or Cloud IAM roles),
maintaining the same level of security as the host process.

## What mConfig protects against, and what not

mConfig prevents **accidental disclosure** of secret values: in logs, `toString()`, tool output,
exports and diagnostic dumps (see [Where secret values may appear](secrets-concept.md#where-secret-values-may-appear)).

mConfig does **not** protect secrets in **process memory**. Whoever can read the memory of the
process - a heap dump, a debugger, an agent attached to the JVM, other code running in the same
process, the operating-system user the process runs as - can read the secrets the application has
loaded. Erasing (see [Memory wiping](secrets-concept.md#memory-wiping)) shortens the time a value is held, which
limits what a later heap dump contains; it is no protection against an attacker with access to the
running process. Protecting secrets from the process itself takes handles instead of values, such as
keys kept in an HSM or a KMS.

## Outside data and the application

mConfig treats as **outside data** everything that comes from outside the program and the library: file contents
and file names, directory layouts, environment variables, paths the operating system announces, values from
network services. It reads such data defensively: bounded sizes, bounded nesting (a file, secret value or API
response nested more than 128 levels deep is refused as a parse error, since 0.9.2), no link leading out of a mounted
directory, no `..` in paths, control characters escaped in log messages.

The **application** using mConfig's API is not treated as an attacker. A path or setting the application passes in
code is its own decision, within its own responsibility.

mConfig's own log file (`LOGGING_REDIRECT_TARGET`, also `MCONFIG_RUNTIME_DEBUG_OUTPUT` if the application delegates
runtime settings) is a deliberate exception: relative paths and `..` are accepted there. We considered restricting
the path's form and decided against it, because that would not limit which file can be named, and we don't present
checks as protection when they don't protect. mConfig only makes sure the write goes to a regular file: a named pipe
would stop `build()` until some process reads from it, and devices and directories are no log files.
The actual security for this works a different way: Whether outside data may choose the log file at all
is the application's decision, by delegating runtime settings or not.

## Trust in configuration locations

A configuration value's scope says where it comes from and who is meant to decide it: `POLICY` and `HOST` the
administrator, `USER` the user, `SESSION` the deployment. mConfig's answer to "where does this value come from?"
(`mconfig ... get <key> -v`, `getScope()`, `getLocation()`) is only as good as the locations behind it. So a location
that the environment can influence gets checks before it is given a scope.

### Paths from the environment

Directories mConfig takes from environment variables (`XDG_CONFIG_HOME`, `XDG_CONFIG_DIRS`, `%AppData%`, ...) must be
absolute and contain no `..` segment; otherwise, they are ignored. 
Company and application name are appended, so such a directory never makes unrelated files configuration.
The one exception, Linux systemd's `ConfigurationDirectory=`, is described below.

### The installation's folder (APPLICATION)

On Windows and macOS, mConfig reads the folder the program was started from (a launcher's, an executable's, the
folder of the JAR started), or the folder given in `FILES_APPLICATION_DIRECTORY`; see
[How it works](how-it-works.md#filesystem-search-paths-fileconfigstorage). APPLICATION ranks above HOST, so
whoever can write to that folder overrides HOST values. For an installation under `C:\Program Files\` or
`/Applications/`, only administrators can. A service started from a folder that users can write to, though, is the
same pattern as the systemd case below. mConfig makes no check here: start services from folders only administrators
can change, or set `FILES_APPLICATION_DIRECTORY` to such a folder.

### POLICY locations

POLICY is for administrator-controlled locations, which mConfig derives from the operating system. The application
cannot register its own POLICY locations outside test mode, unless it sets `ALLOW_APPLICATION_POLICY_LOCATIONS` in
code. See [POLICY locations registered by the application](config-features.md#policy-locations-registered-by-the-application).

### Declared secret directories

Docker/Compose and Podman secrets and systemd credentials are read once the application declares their directories
in `MOUNTED_SECRETS_DIRECTORIES` (since 0.9.2): in code or in the component file, absolute paths only. An environment
variable declares one only if the application delegates runtime settings in code (`ALLOW_MCONFIG_RUNTIME_SETTINGS`).
Nothing of this kind is detected automatically, and the `_FILE` convention (an environment variable naming a secret file) is not
supported: an outside value would choose which file is read as a secret. Doing so would be a security risk.
Declare the directory instead, in MOUNTED_SECRETS_DIRECTORIES.

### systemd `ConfigurationDirectory=`

Since 0.9.2, on Linux, mConfig reads the directories systemd announces in `$CONFIGURATION_DIRECTORY`: directly
(`/etc/shop/network.properties`), ranking above the other directories of the scope, `HOST` under `/etc` and `USER`
under the home directory (user units).
The variable is only a pointer, and whoever starts the process can set it. So mConfig uses it only if all of these conditions hold:

- not in test mode, not with `FILES_NO_DEFAULT_DIRECTORIES`, and `FILES_SYSTEMD_CONFIGURATION_DIRECTORY` is not false;
- the process is the unit's **main process**: `$SYSTEMD_EXEC_PID` is the process's own ID. Child processes, which
  inherit the variable (a helper script, the `mconfig` CLI started from the service), don't use it;
- the **ownership check** passes. mConfig trusts the target, not the pointer: for `HOST`, the resolved directory and
  every parent up to `/` are owned by root and writable neither by group nor by others, which is what
  `ConfigurationDirectory=` creates (`/etc/<name>`, root, 0755), and how sshd's `StrictModes` judges
  `authorized_keys`. For `USER`, the directory is owned by the current user, its parents by that user or root, none
  writable by group or others. A directory that fails gives a WARNING naming the path and the reason, and is not
  used. The check is repeated before every read of the directory.

`mconfig search-paths` marks such a directory `(from systemd ConfigurationDirectory=)`, so "where does this value
come from?" also answers why mConfig looked there.

**This is a best effort, and limited.** Without native operating-system calls, Java does not see:

- POSIX ACLs (`setfacl`): a directory with mode 0755 and an ACL entry giving someone else write access passes;
- bind mounts in namespaces: a user's directory mounted onto `/etc/x` looks root-owned;
- SELinux and AppArmor labels, immutable flags, capabilities;
- changes between two reads: the check runs at start and again before each read of the directory, and a directory
  that fails then delivers nothing, so values read from it before are dropped (`FS_DISCOVERY_DIRECTORY_UNTRUSTED`
  event). A read happens when a file in it changes; a permission change alone causes none, and permissions restored
  before the next read pass;
- the files inside the directory: only the directory and its parents are checked. Others cannot create files in a
  directory they cannot write to, but a file the administrator gave to another owner passes.

The main-process check can be faked as well (a shell's `exec` keeps the process ID), which is why the ownership check
exists. The gain is moderate: a user who controls the environment can override `HOST` values through their own
`USER` files anyway. What the checks keep true is the label: a value shown as `HOST` comes from a directory only the
administrator can change, also for services without a home directory.

**Alternative considered:** a full check through native calls (`stat`, ACLs, mount information, via JNI or JNA). It
was not taken: it needs native code in the core path, and still could not promise more than the platform's own
tools. Environments where the limits above matter switch the feature off:
`FILES_SYSTEMD_CONFIGURATION_DIRECTORY=false` in the component file, or `FilesystemFeatures.SYSTEMD_CONFIGURATION_DIRECTORY`
set to false in code. Then configuration comes only from
the documented standard directories and from what the application declares.

### Test mode

In test mode, mConfig reads none of the machine's configuration directories, environment-derived ones included, and
writes nowhere but the test directories. See [Test Mode](test-mode.md).
