<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\Collection;

final class Collections extends AbstractResource
{
    /**
     * Opens a one-time virtual account for a bank transfer. Safe to retry while it is pending.
     *
     * @param array{amount: string, description: string, currency?: string, destinationAccountId?: string, reference?: string, metadata?: array<string, mixed>} $params
     */
    public function create(array $params): Collection
    {
        $ref = Payments::checkoutReference($params['reference'] ?? null);
        V::keys($params, ['amount', 'description', 'currency', 'destinationAccountId', 'reference', 'metadata'], $ref);
        $body = [
            'reference' => $ref,
            'amount' => V::amount($params['amount'] ?? null, 'amount', $ref),
            'currency' => V::currency($params['currency'] ?? null, $ref),
            'description' => V::required($params['description'] ?? null, 'description', $ref),
        ];
        $dest = V::optional($params['destinationAccountId'] ?? null, 'destinationAccountId', $ref);
        if ($dest !== null) {
            $body['destinationAccountId'] = $dest;
        }
        $meta = V::metadata($params['metadata'] ?? null, $ref);
        if ($meta !== null) {
            $body['metadata'] = $meta;
        }

        return $this->call(
            new RequestSpec('POST', '/api/v1/collect/initiate', 'idempotent', body: $body, reference: $ref, checkHint: '$client->transactions->retrieve($reference)'),
            self::wrap(Collection::class, 'reference', $ref),
        );
    }
}
