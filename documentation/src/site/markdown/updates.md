---
description: "How mConfig picks up changed configuration while the application runs: read values on use, subscribe to update notifications, tune checks."
---
# 3.3 Updates

mConfig automatically detects and uses updates in the configuration sources.

Thus, if you access Configuration contents, you'll receive the current values.

Conversely, if you store the values you got from the mConfig Configuration in a
local variable, that variable won't receive updates, of course.

Now for the details.

## Update notifications

While the easiest way to use mConfig is just to `get()` from the Configuration
whenever you need a value - there are library objects created using the values
values, where you can't pass an mConfig handle. You would need to reinstantiate
these, or do similar things.

For this purpose, you can subscribe to changes, providing a callback which will
get executed when a change occurs.

### Location-level updates
```java
Configuration.subscribeToUpdates(Consumer<ConfigLocation> listener)
Configuration.unsubscribeFromUpdates(Consumer<ConfigLocation> listener)
```

The callback is called once per changed layer, with that layer's `ConfigLocation` (you can get the scope from
it, for example), **after** the layer has been read anew: reading the configuration in the callback returns the new
values. It is called only when a value actually differs; a source that is read again without a change tells nobody.
Layers that appear after you subscribed count too: a configuration file created later, or a layer `put()` creates.

All scopes are checked by default, RUNTIME included; `UPDATE_CHECK_SCOPES` limits them for the whole factory.

### Entry-level updates
```java
Configuration.subscribeToUpdates(String fullKey, Consumer<ConfigLocation> listener)
```
Subscribe to changes of individual entries by their full key: the callback is called with the location of each layer
in which the entry's value changed, appeared or disappeared, after that layer has been read anew.

Unsubscribe with `Configuration.unsubscribeFromUpdates(Consumer<ConfigLocation> listener)`
when you don't need it anymore. While anyone is subscribed, the configuration keeps a digest of each value to
compare with (a keyed hash, never the value itself, so secrets are not kept as text for this).

Every `Configuration` instance reading a changed source is told, also several instances of one configuration (for
example, opened with different schemas). Callbacks run on a shared thread pool; keep them short.

## Values that belong together

A changed source is swapped in whole: mConfig reads it anew into a new layer and only then replaces the old one.
One read therefore sees either the old content of a file or the new, never half of it, and never nothing.

Two reads are two lookups, though. If `db/host` and `db/port` are read one after the other, a change can arrive
between the two calls, and the host can come from the old file and the port from the new one. For values that only
make sense together:

- **Keep them in one entry** where the format allows it, e.g. `db/url = jdbc:postgresql://db1.example.org:5432/app`.
  One entry is always consistent.
- **Read them together into an object of your own, and use only that object**: an immutable record built at
  start, and built anew in an update callback (see above). This makes a mix rare, but does not rule it out: a
  further change can arrive while the callback reads. You lose the live updates, though.
- **Leave such sources out of the checks**: `UPDATE_CHECK_SCOPES` limits the scopes checked for changes, for the
  whole factory; values from the other scopes then change only with a restart.

A change to two files, e.g. the host in a `HOST` file and the port in a `USER` file, is noticed per file and arrives
as two changes in any case.

A read-only snapshot, which keeps a set of reads consistent with each other, is planned for `mconfigutil`.
Grouping values via Schema is also considered.

## Update settings

To reduce overhead, mConfig limits periodic checks for new content to every *x* milliseconds.
You can configure this with the feature [`ConfigFeature.UPDATE_CHECK_FREQUENCY_MS`](config-features.md) (defaults to 2000 ms).
One background thread per factory runs the checks, however many configurations it serves.

Setting `UPDATE_CHECK_FREQUENCY_MS` to `0` disables the background check thread. Checks then run
synchronously on every value access instead, which costs more per read; use it only when you need
changes to be visible immediately.

## How each storage notices changes

Each storage notices changes in its own way; mConfig then reads the changed location anew and tells the
subscribers. If reading anew fails (the server is unreachable, an error status), the values read before stay in use
and a `SOURCE_UNAVAILABLE` event says so; mConfig tries again later. "Not found" and "access refused" are answers,
not outages: those values go.

| Storage | How a change is noticed |
|:--------|:------------------------|
| Files (also mounted ConfigMap volumes) | The operating system's file watch, including the kubelet's `..data` swap; a file created later is noticed too. |
| Mounted Secret volumes (`mconfigsourcemountedsecrets`) | Checked at every interval: the `..data` link the kubelet swaps on rotation, or the files' names, sizes and times. Contents are not read for the check. |
| Kubernetes API (both modules) | A watch per ConfigMap or Secret. A watch the API server ends is started anew after reading the resource again, so changes made meanwhile arrive; after errors, with a delay of 1 s up to 60 s. |
| Vault, AWS Secrets Manager | Read again every `pollIntervalMs`, per secret path; subscribers are told only when a value differs. Each read is a call to the service: choose the interval accordingly. |
| ZooKeeper | The client's node cache. |
| Environment variables, JAR resources | They don't change while the program runs. |
| Windows registry | Not checked yet: registry changes are read at the next start. |
