`bash build.sh /absolute/path/libsurface_plugin_files.dylib` builds the v1 ABI
on macOS 11+; optionally set `SURFACE_MACOS_ARCH`.

`pick` presents the system open panel asynchronously on the main thread,
returns null on cancellation, and reads at most 1 MiB of a selected regular
file off the UI thread. The host polls the returned request handle.
Recognized MIME types and
image/audio/video/text wildcards are supported. A sandboxed app needs the
user-selected read-only file entitlement.
