<?php

declare(strict_types=1);

namespace PayPetal\Http;

/**
 * Sends one HTTP request. Implement this only to plug in a custom stack or a test double; most applications
 * use the built-in cURL transport or pass a PSR-18 client as `httpClient`.
 *
 * Implementations must not follow redirects, and must throw {@see TransportException} when no response was
 * received, saying whether the request could have reached the server.
 */
interface Transport
{
    /**
     * @param array<string, string> $headers lower-case names
     *
     * @throws TransportException
     */
    public function send(
        string $method,
        string $url,
        #[\SensitiveParameter] array $headers,
        #[\SensitiveParameter] ?string $body,
        float $timeoutSeconds,
    ): TransportResponse;
}
