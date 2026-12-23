<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** Too many requests (HTTP 429). */
class RateLimitException extends PayPetalException
{
    private ?int $retryAfter = null;

    /** @internal */
    public function setRetryAfter(?int $seconds): void
    {
        $this->retryAfter = $seconds;
    }

    /** Seconds to wait before trying again, from the `Retry-After` header. */
    public function getRetryAfter(): ?int
    {
        return $this->retryAfter;
    }
}
