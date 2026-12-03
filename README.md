# SurfacePHP Files

Optional Android plugin (`surfacephp/files`, MIT).

```php
use Surface\Files\Files;

Files::pick('image/*')->then(function (?array $file) {
    if ($file !== null) {
        $bytes = base64_decode($file['base64'], true);
    }
});
```

`pick()` opens the Android Storage Access Framework document picker, then reads the single user-selected document. Its `Surface\NativeRequest` resolves to `null` on cancellation or an array containing `base64`, byte `size`, and `mimeType` (string or `null`). A document may contain at most 1 MiB; larger files and inaccessible documents fail through the request's error handler. No broad storage permission or persistent URI grant is used. One picker can be open at a time.
