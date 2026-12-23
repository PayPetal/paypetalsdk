<?php

declare(strict_types=1);

namespace PayPetal\Http;

use Psr\Http\Client\ClientInterface;
use Psr\Http\Client\NetworkExceptionInterface;
use Psr\Http\Client\RequestExceptionInterface;
use Psr\Http\Message\RequestFactoryInterface;
use Psr\Http\Message\StreamFactoryInterface;

/**
 * Sends requests through any PSR-18 client (Guzzle, Symfony HttpClient, ...).
 *
 * Configure timeouts and proxies on the client itself: PSR-18 has no per-request timeout. The client must not
 * follow redirects (Guzzle's PSR-18 `sendRequest` does not).
 */
final class Psr18Transport implements Transport
{
    public function __construct(
        private readonly ClientInterface $client,
        private readonly RequestFactoryInterface $requestFactory,
        private readonly StreamFactoryInterface $streamFactory,
    ) {
    }

    public function send(
        string $method,
        string $url,
        #[\SensitiveParameter] array $headers,
        #[\SensitiveParameter] ?string $body,
        float $timeoutSeconds,
    ): TransportResponse {
        $request = $this->requestFactory->createRequest($method, $url);
        foreach ($headers as $name => $value) {
            $request = $request->withHeader($name, $value);
        }
        if ($body !== null) {
            $request = $request->withBody($this->streamFactory->createStream($body));
        }
        $kind = null;
        $detail = '';
        try {
            $response = $this->client->sendRequest($request);
        } catch (RequestExceptionInterface $e) {
            // The request was invalid and was not sent.
            $kind = TransportException::NOT_SENT;
            $detail = get_class($e);
        } catch (NetworkExceptionInterface $e) {
            $kind = self::classifyNetwork($e);
            $detail = get_class($e);
        } catch (\Psr\Http\Client\ClientExceptionInterface $e) {
            $kind = TransportException::RESET;
            $detail = get_class($e);
        }
        // Thrown outside the catch blocks, never chained: PSR-18 exceptions carry the request and its headers.
        if ($kind !== null || !isset($response)) {
            throw new TransportException($kind ?? TransportException::RESET, $detail);
        }

        $out = [];
        foreach ($response->getHeaders() as $name => $values) {
            $out[strtolower((string) $name)] = implode(', ', $values);
        }

        return new TransportResponse($response->getStatusCode(), $out, (string) $response->getBody());
    }

    /**
     * Only Guzzle reports the cURL error number, so other clients' network errors are treated as "may have
     * reached the server". That is the safe choice: it never retries a call that moves money.
     *
     * @return TransportException::*
     */
    private static function classifyNetwork(NetworkExceptionInterface $e): string
    {
        if (method_exists($e, 'getHandlerContext')) {
            /** @var mixed $ctx */
            $ctx = $e->getHandlerContext();
            $errno = is_array($ctx) && is_int($ctx['errno'] ?? null) ? $ctx['errno'] : null;
            if (in_array($errno, [1, 3, 5, 6, 7, 35, 51, 58, 60, 77, 83, 90], true)) {
                return TransportException::NOT_SENT;
            }
            if ($errno === 28) {
                return TransportException::TIMEOUT;
            }
        }

        return TransportException::RESET;
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['client' => get_class($this->client)];
    }
}
