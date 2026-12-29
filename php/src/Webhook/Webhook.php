<?php

declare(strict_types=1);

namespace PayPetal\Webhook;

use PayPetal\Exception\SignatureVerificationException;
use PayPetal\Internal\Json;
use PayPetal\Model\PaymentCompletedEvent;
use PayPetal\Model\PayoutEvent;
use PayPetal\Model\TrustCoreEvent;
use PayPetal\Model\TrustCoreMilestoneEvent;
use PayPetal\Model\TrustVaultEvent;
use PayPetal\PayPetalObject;

/**
 * Webhook verification without a client. PayPetal signs each webhook with your webhook secret: the
 * `X-PayPetal-Signature` header is the lower-case hex HMAC-SHA256 of the raw request body.
 */
final class Webhook
{
    private const PAYLOADS = [
        'payment.completed' => PaymentCompletedEvent::class,
        'trustcore.payment.paid' => TrustCoreEvent::class,
        'trustcore.payment.completed' => TrustCoreEvent::class,
        'trustcore.payment.refund' => TrustCoreEvent::class,
        'trustcore.milestone.released' => TrustCoreMilestoneEvent::class,
        'trustcore.milestone.failed' => TrustCoreMilestoneEvent::class,
        'trustvault.milestone.released' => TrustVaultEvent::class,
        'trustvault.payment.completed' => TrustVaultEvent::class,
        'payout.successful' => PayoutEvent::class,
        'payout.failed' => PayoutEvent::class,
    ];

    /**
     * Verifies the signature, then parses the event.
     *
     * @param string               $rawBody          the exact request body (`file_get_contents('php://input')`,
     *                                               `$request->getContent()`); never re-encoded JSON
     * @param string|null          $signature        the `X-PayPetal-Signature` header
     * @param string|list<string>  $secret           your webhook secret, or several during rotation
     * @param (\Closure(): float)|null $now  current time in seconds (tests)
     * @param int|null             $toleranceSeconds if set, reject events whose `timestamp` is further than this
     *                                               from now. Off by default: redeliveries keep the original timestamp.
     *
     * @throws SignatureVerificationException
     */
    public static function constructEvent(
        string $rawBody,
        ?string $signature,
        #[\SensitiveParameter] string|array $secret,
        ?int $toleranceSeconds = null,
        ?\Closure $now = null,
    ): WebhookEvent {
        $given = self::signatureBytes($signature);
        if (!self::matches($rawBody, $given, self::secrets($secret))) {
            throw new SignatureVerificationException(
                'Webhook signature does not match. Check that you use the raw body and the right webhook secret.',
                errorCode: 'signature_mismatch',
            );
        }
        try {
            $payload = Json::decode($rawBody);
        } catch (\JsonException) {
            throw new SignatureVerificationException('Webhook body is not valid JSON.', errorCode: 'invalid_payload');
        }
        if (!is_array($payload) || ($payload !== [] && array_is_list($payload))) {
            throw new SignatureVerificationException('Webhook body is not a JSON object.', errorCode: 'invalid_payload');
        }
        $data = Json::normalizeMetadata($payload);
        assert(is_array($data));
        if ($toleranceSeconds !== null) {
            $ts = $data['timestamp'] ?? null;
            $current = $now !== null ? $now() : microtime(true);
            $stamp = null;
            if (is_string($ts)) {
                try {
                    $stamp = (float) (new \DateTimeImmutable($ts))->format('U.u');
                } catch (\Exception) {
                    $stamp = null;
                }
            }
            if ($stamp === null || abs($current - $stamp) > $toleranceSeconds) {
                throw new SignatureVerificationException('Webhook timestamp is outside the allowed tolerance.', errorCode: 'timestamp_outside_tolerance');
            }
        }
        $name = is_string($data['event'] ?? null) ? $data['event'] : '';
        $class = self::PAYLOADS[$name] ?? null;
        if ($class === null) {
            return new WebhookEvent('unknown', new PayPetalObject($data), $name);
        }

        return new WebhookEvent($name, new $class($data), $name);
    }

    /**
     * True if `$signature` is the HMAC-SHA256 of `$rawBody` under any of the secrets (constant-time).
     *
     * @param string|list<string> $secret
     */
    public static function verifySignature(string $rawBody, ?string $signature, #[\SensitiveParameter] string|array $secret): bool
    {
        try {
            $given = self::signatureBytes($signature);
        } catch (SignatureVerificationException) {
            return false;
        }

        return self::matches($rawBody, $given, self::secrets($secret));
    }

    /**
     * The key to de-duplicate deliveries on: `event:reference`, plus `:milestoneId` for milestone events. Failure
     * events also include their `timestamp`, so a milestone that fails twice is not dropped.
     */
    public static function dedupeKey(WebhookEvent $event): string
    {
        $d = $event->data;
        $name = $event->eventName !== '' ? $event->eventName : $event->type;
        $ref = $d['reference'];
        $id = $d['id'];
        $parts = [$name, is_string($ref) ? $ref : (is_string($id) ? $id : '')];
        if (str_contains($name, '.milestone.')) {
            $mid = $d['milestoneId'];
            $nested = $d['milestone'];
            if (!is_string($mid) && $nested instanceof \ArrayAccess) {
                $mid = $nested['milestoneId'];
            }
            $parts[] = is_string($mid) ? $mid : '';
        }
        $ts = $d['timestamp'];
        if (str_ends_with($name, '.failed') || ($parts[1] === '' && is_string($ts))) {
            $parts[] = is_string($ts) ? $ts : '';
        }

        return implode(':', $parts);
    }

    /** @param list<string> $secrets */
    private static function matches(string $body, string $given, array $secrets): bool
    {
        $ok = false;
        foreach ($secrets as $s) {
            if (hash_equals(hash_hmac('sha256', $body, $s, true), $given)) {
                $ok = true;
            }
        }

        return $ok;
    }

    /**
     * @param string|array<array-key, mixed> $secret
     *
     * @return list<string>
     */
    private static function secrets(#[\SensitiveParameter] string|array $secret): array
    {
        $items = is_string($secret) ? [$secret] : $secret;
        $out = array_values(array_filter($items, static fn (mixed $s): bool => is_string($s) && $s !== ''));
        if ($out === []) {
            throw new SignatureVerificationException('Pass your webhook secret (or a list of secrets during rotation).', errorCode: 'missing_secret');
        }

        /** @var list<string> $out */
        return $out;
    }

    private static function signatureBytes(?string $signature): string
    {
        if ($signature === null || trim($signature) === '') {
            throw new SignatureVerificationException('Missing X-PayPetal-Signature header.', errorCode: 'missing_signature');
        }
        $value = strtolower(trim($signature));
        if (preg_match('/^[0-9a-f]{64}$/', $value) !== 1) {
            throw new SignatureVerificationException('X-PayPetal-Signature is not a SHA-256 hex digest.', errorCode: 'invalid_signature_format');
        }

        return (string) hex2bin($value);
    }
}
