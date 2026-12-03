# Linux file picker

Uses Zenity, or KDialog if Zenity is not installed. Reads only the selected regular file, with a 1 MiB limit. The `file` utility detects the MIME type from the actual read bytes; restricted MIME requests fail if detection cannot establish a match. Returns `null` on cancellation.
