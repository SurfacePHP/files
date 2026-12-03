<?php

declare(strict_types=1);

namespace Surface\Files;

use Surface\Native;
use Surface\NativeRequest;

final class Files
{
    public static function pick(string $mimeType = '*/*'): NativeRequest
    {
        return Native::request('files', 'pick', compact('mimeType'));
    }
}
