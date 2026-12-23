<?php

declare(strict_types=1);

namespace PayPetal\TokenStore;

use PayPetal\Internal\Secret;

/**
 * A cached access token. The token itself is hidden from var_dump, print_r, var_export and json_encode.
 */
final class StoredToken implements \JsonSerializable
{
    private Secret $token;

    /**
     * @param string $accessToken the bearer token
     * @param float  $expiresAt   seconds since the epoch after which the token must not be used
     */
    public function __construct(#[\SensitiveParameter] string $accessToken, public readonly float $expiresAt)
    {
        $this->token = new Secret($accessToken);
    }

    public function accessToken(): string
    {
        return $this->token->reveal();
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return ['accessToken' => '[REDACTED]', 'expiresAt' => $this->expiresAt];
    }

    /** @return array<string, mixed> */
    public function jsonSerialize(): array
    {
        return $this->__debugInfo();
    }
}
