<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\PaymentLink;

final class Payments extends AbstractResource
{
    /**
     * Creates a payment link. Safe to retry: the same `reference` returns the same link, so the SDK retries
     * timeouts and server errors with the reference it pinned (generated if you omit it).
     *
     * @param array{amount: string, description: string, redirectUrl: string, currency?: string, reference?: string, metadata?: array<string, mixed>} $params
     */
    public function create(array $params): PaymentLink
    {
        $ref = self::checkoutReference($params['reference'] ?? null);
        V::keys($params, ['amount', 'description', 'redirectUrl', 'currency', 'reference', 'metadata'], $ref);
        $body = [
            'reference' => $ref,
            'amount' => V::amount($params['amount'] ?? null, 'amount', $ref),
            'currency' => V::currency($params['currency'] ?? null, $ref),
            'description' => V::required($params['description'] ?? null, 'description', $ref),
            'redirectUrl' => V::url($params['redirectUrl'] ?? null, 'redirectUrl', $ref),
        ];
        $meta = V::metadata($params['metadata'] ?? null, $ref);
        if ($meta !== null) {
            $body['metadata'] = $meta;
        }

        return $this->call(
            new RequestSpec('POST', '/api/v1/pay/initiate', 'idempotent', body: $body, reference: $ref, checkHint: '$client->transactions->retrieve($reference)'),
            self::wrap(PaymentLink::class, 'reference', $ref),
        );
    }

    /** @internal */
    public static function checkoutReference(mixed $given): string
    {
        if ($given === null) {
            return V::generateReference();
        }
        $ref = V::required($given, 'reference');

        return V::pattern($ref, V::CHECKOUT_REFERENCE, 'reference', 'reference must be 14 to 64 characters: letters, digits, "-", "_" or ".".', $ref);
    }
}
