<?php

declare(strict_types=1);

namespace PayPetal\TokenStore;

use Psr\SimpleCache\CacheInterface;

/**
 * Stores tokens in any PSR-16 cache (Laravel's `Cache::store()`, Symfony's `Psr16Cache`, APCu,
 * Memcached adapters...).
 *
 * Why: under PHP-FPM each request starts with empty memory. Without a shared cache every request logs in
 * again, which is slow and quickly hits the login rate limit. With one, all workers share a token that is
 * renewed an hour before it expires.
 *
 * The cache entry holds the access token (never your secret key). Use a cache that only your servers can read.
 */
final class PsrSimpleCacheTokenStore implements TokenStore
{
    public function __construct(private readonly CacheInterface $cache)
    {
    }

    public function get(string $key): ?StoredToken
    {
        $value = $this->cache->get(self::safeKey($key));
        if (!is_array($value) || !is_string($value['t'] ?? null) || !is_numeric($value['e'] ?? null)) {
            return null;
        }

        return new StoredToken($value['t'], (float) $value['e']);
    }

    public function set(string $key, StoredToken $token, int $ttlSeconds): void
    {
        $this->cache->set(self::safeKey($key), ['t' => $token->accessToken(), 'e' => $token->expiresAt], $ttlSeconds);
    }

    public function delete(string $key): void
    {
        $this->cache->delete(self::safeKey($key));
    }

    /** PSR-16 reserves `{}()/\@:` in keys, so the colons are replaced. */
    private static function safeKey(string $key): string
    {
        return str_replace([':', '{', '}', '(', ')', '/', '\\', '@'], '.', $key);
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['cache' => get_class($this->cache)];
    }
}
