<?php

declare(strict_types=1);

namespace PayPetal\Webhook;

use PayPetal\Exception\SignatureVerificationException;

/**
 * Webhook helpers bound to a client's webhook secret: `$client->webhooks->constructEvent($rawBody, $signature)`.
 */
final class Webhooks
{
    /** @param \Closure(): ?string $defaultSecret */
    public function __construct(private readonly \Closure $defaultSecret)
    {
    }

    /**
     * @see Webhook::constructEvent()
     *
     * @param string|list<string>|null $secret defaults to the client's webhook secret
     * @param (\Closure(): float)|null $now
     *
     * @throws SignatureVerificationException
     */
    public function constructEvent(string $rawBody, ?string $signature, #[\SensitiveParameter] string|array|null $secret = null, ?int $toleranceSeconds = null, ?\Closure $now = null): WebhookEvent
    {
        return Webhook::constructEvent($rawBody, $signature, $this->secret($secret), $toleranceSeconds, $now);
    }

    /** @param string|list<string>|null $secret */
    public function verifySignature(string $rawBody, ?string $signature, #[\SensitiveParameter] string|array|null $secret = null): bool
    {
        return Webhook::verifySignature($rawBody, $signature, $this->secret($secret));
    }

    public function dedupeKey(WebhookEvent $event): string
    {
        return Webhook::dedupeKey($event);
    }

    /**
     * @param string|list<string>|null $secret
     *
     * @return string|list<string>
     */
    private function secret(#[\SensitiveParameter] string|array|null $secret): string|array
    {
        if ($secret !== null) {
            return $secret;
        }
        $s = ($this->defaultSecret)();
        if ($s === null || $s === '') {
            throw new SignatureVerificationException('Pass your webhook secret (or a list of secrets during rotation).', errorCode: 'missing_secret');
        }

        return $s;
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return [];
    }
}
