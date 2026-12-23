<?php

declare(strict_types=1);

namespace PayPetal\Internal;

use PayPetal\TokenStore\StoredToken;
use PayPetal\TokenStore\TokenStore;

/**
 * Caches the access token, renews it an hour before expiry and replaces it after a 401.
 *
 * PHP runs one request at a time per process, so at most one login happens per process at once.
 *
 * @internal
 */
final class TokenManager
{
    public const RENEW_BEFORE_S = 3600.0;
    public const MAX_TOKEN_LIFETIME_S = 7 * 24 * 3600.0;

    private ?StoredToken $memo = null;

    /**
     * @param \Closure(): array{0: string, 1: mixed} $login returns [accessToken, expireAt]
     */
    public function __construct(
        private readonly TokenStore $store,
        private readonly string $key,
        private readonly Clock $clock,
        private readonly \Closure $login,
    ) {
    }

    public function getToken(): StoredToken
    {
        if ($this->memo !== null && $this->usable($this->memo)) {
            return $this->memo;
        }
        $cached = $this->store->get($this->key);
        if ($cached !== null && $this->usable($cached)) {
            return $this->memo = $cached;
        }
        $started = $this->clock->now();
        [$accessToken, $expireAt] = ($this->login)();
        $token = new StoredToken($accessToken, self::resolveExpiry($started, $expireAt));
        $ttl = (int) ($token->expiresAt - self::RENEW_BEFORE_S - $this->clock->now());
        if ($ttl > 0) {
            $this->store->set($this->key, $token, $ttl);
        }

        return $this->memo = $token;
    }

    /** Drops a token the API rejected, unless it has already been replaced. */
    public function invalidate(StoredToken $failed): void
    {
        if ($this->memo !== null && !hash_equals($this->memo->accessToken(), $failed->accessToken())) {
            return;
        }
        $this->memo = null;
        $cached = $this->store->get($this->key);
        if ($cached === null || hash_equals($cached->accessToken(), $failed->accessToken())) {
            $this->store->delete($this->key);
        }
    }

    private function usable(StoredToken $t): bool
    {
        return $t->accessToken() !== '' && $this->clock->now() < $t->expiresAt - self::RENEW_BEFORE_S;
    }

    public static function parseExpireAt(mixed $value): ?float
    {
        if (!is_string($value) || strlen($value) < 16) {
            return null;
        }
        $text = trim($value);
        if (preg_match('/(Z|[+-]\d{2}:?\d{2})$/', $text) !== 1) {
            return null; // no timezone: ambiguous
        }
        try {
            $dt = new \DateTimeImmutable($text);
        } catch (\Exception) {
            return null;
        }

        return (float) $dt->format('U.u');
    }

    private static function resolveExpiry(float $started, mixed $expireAt): float
    {
        $parsed = self::parseExpireAt($expireAt);
        if ($parsed === null) {
            // Unreadable expiry: usable for this call, renewed on the next.
            return $started + self::RENEW_BEFORE_S + 60;
        }

        return min($parsed, $started + self::MAX_TOKEN_LIFETIME_S);
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['key' => $this->key, 'token' => '[REDACTED]'];
    }
}
