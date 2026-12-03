Uses the Windows common file dialog. The MIME filter is based on recognized extensions (not content inspection); unsupported specific MIME types return an error. Selection is limited to 1 MiB and cancellation returns null.

Build with `cargo xwin build --release --target x86_64-pc-windows-msvc`. Windows runtime behavior has not been tested.
