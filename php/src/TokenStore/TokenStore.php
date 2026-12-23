<?php

declare(strict_types=1);

namespace PayPetal\TokenStore;

/**
 * Where access tokens are cached.
 *
 * Keys look like `paypetal:token:v1:{environment}:{hash}:{appId}` and never contain your secret key.
 *
 * Under PHP-FPM every request starts with empty memory, so the default {@see MemoryTokenStore} logs in on
 * every request. Use a shared store such as {@see PsrSimpleCacheTokenStore} in production.
 */
interface TokenStore
{
    public function get(string $key): ?StoredToken;

    public function set(string $key, StoredToken $token, int $ttlSeconds): void;

    public function delete(string $key): void;
}
