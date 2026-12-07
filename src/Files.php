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

    /** Open a user-selected document for bounded, sequential reads on Android. */
    public static function open(string $mimeType = '*/*'): NativeRequest
    {
        return Native::request('files', 'open', compact('mimeType'));
    }

    public static function read(string $id): NativeRequest
    {
        return Native::request('files', 'read', compact('id'));
    }

    public static function close(string $id): NativeRequest
    {
        return Native::request('files', 'close', compact('id'));
    }
}
