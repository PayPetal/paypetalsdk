<?php

declare(strict_types=1);

namespace PayPetal\Internal;

/**
 * One API call and how it may be retried after a timeout, a reset or a 5xx:
 *
 * - `read`: no side effects; always retried.
 * - `idempotent`: the server deduplicates on the pinned reference; retried.
 * - `unsafe`: never retried; the error is flagged outcome-unknown.
 *
 * Whatever the policy, 429s (after Retry-After), requests that provably never reached the server and one 401
 * after re-login are retried: none of them can have taken effect.
 *
 * @internal
 */
final class RequestSpec
{
    /** @var \WeakMap<RequestSpec, mixed>|null */
    private static ?\WeakMap $bodies = null;

    /**
     * @param 'GET'|'POST'|'PUT'|'DELETE'     $method
     * @param 'read'|'idempotent'|'unsafe'    $policy
     * @param array<string, string|int>|null $query
     * @param list<string>                    $outcomeUnknownCodes
     */
    public function __construct(
        public readonly string $method,
        public readonly string $path,
        public readonly string $policy,
        public readonly ?array $query = null,
        #[\SensitiveParameter] mixed $body = null,
        public readonly ?string $reference = null,
        public readonly array $outcomeUnknownCodes = [],
        public readonly bool $outcomeUnknownOn5xx = false,
        public readonly ?string $checkHint = null,
        public readonly bool $noAuth = false,
    ) {
        self::$bodies ??= new \WeakMap();
        self::$bodies[$this] = $body;
    }

    /**
     * The request body. Kept out of the object's properties (in a static map) so that dumping a spec, or an
     * exception trace that contains one, never shows a code or the login payload.
     */
    public function body(): mixed
    {
        return self::$bodies[$this] ?? null;
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return ['method' => $this->method, 'path' => $this->path, 'policy' => $this->policy, 'body' => '[REDACTED]'];
    }
}
