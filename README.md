<p align="center">
  <a href="https://github.com/SurfacePHP/surface"><img src="docs/banner.svg" alt="SurfacePHP Files" width="100%"></a>
</p>

<p align="center"><strong>Pick a document or read a large file one chunk at a time.</strong></p>

<p align="center">
  <a href="https://packagist.org/packages/surfacephp/files"><img alt="Packagist downloads" src="https://img.shields.io/packagist/dt/surfacephp/files?style=flat-square&amp;logo=packagist"></a>
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="#usage">Usage</a> ·
  <a href="src/Files.php">PHP API</a> ·
  <a href="https://github.com/SurfacePHP/surface/blob/main/docs/plugins.md">Plugin guide</a> ·
  <a href="LICENSE">MIT</a> ·
  <a href="#sponsors">Sponsors</a>
</p>

## Installation

```sh
composer require surfacephp/files
```

Rebuild your app. [Platform support](https://github.com/SurfacePHP/surface/blob/main/docs/plugin-platforms.md)

## Usage

For images up to 1 MiB, `pick()` returns the file contents. Cancellation returns `null`.

```php
use Surface\Files\Files;

Files::pick('image/*')->then(function (?array $file): void {
    if ($file !== null) {
        echo $file['size'], ' bytes';
    }
});
```

<details>
<summary>API notes and limitations</summary>

`pick()` opens the Android Storage Access Framework document picker, then reads the single user-selected document. Its `Surface\NativeRequest` resolves to `null` on cancellation or an array containing `base64`, byte `size`, and `mimeType` (string or `null`). A document may contain at most 1 MiB; larger files and inaccessible documents fail through the request's error handler. No broad storage permission or persistent URI grant is used. One picker can be open at a time.

For large documents on Android, use `Files::open($mimeType)`. It returns
`null` on cancellation or a handle containing `id`, `name`, `size`, and
`mimeType` (metadata may be null). `Files::read($id)` reads the next chunk
of at most 64 KiB as `['base64' => ..., 'eof' => bool]`. Read sequentially
until EOF, then call `Files::close($id)` to release the stream. Opening
another document closes the previous stream. All three operations return
`NativeRequest`; handle failures through the error callback.

</details>

## Sponsors

**Fully funded by [Layeron](https://layeron.dev).** · [Open Collective](https://opencollective.com/surfacephp) · [Become a sponsor](https://github.com/SurfacePHP/surface#sponsors)
