<?php

declare(strict_types=1);

namespace PayPetal;

/**
 * A result together with its HTTP response metadata.
 *
 * @template T
 */
final class ApiResponse
{
    /**
     * @param T                     $data
     * @param array<string, string> $headers lower-case names
     */
    public function __construct(
        public readonly mixed $data,
        public readonly int $status,
        public readonly array $headers,
        public readonly ?string $responseCode = null,
        public readonly ?string $message = null,
    ) {
    }
}
