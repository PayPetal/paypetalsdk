<?php

declare(strict_types=1);

namespace PayPetal\TokenStore;

/**
 * Caches tokens in this PHP process only (the default).
 *
 * Fine for CLI workers, queues and long-running servers (RoadRunner, Swoole, FrankenPHP worker mode). Under
 * PHP-FPM or mod_php memory is reset for each request, so use {@see PsrSimpleCacheTokenStore} there.
 */
final class MemoryTokenStore implements TokenStore
{
    /** @var array<string, StoredToken> */
    private array $tokens = [];

    public function get(string $key): ?StoredToken
    {
        return $this->tokens[$key] ?? null;
    }

    public function set(string $key, StoredToken $token, int $ttlSeconds): void
    {
        $this->tokens[$key] = $token;
    }

    public function delete(string $key): void
    {
        unset($this->tokens[$key]);
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return array_map(static fn (): string => '[REDACTED]', $this->tokens);
    }
}
