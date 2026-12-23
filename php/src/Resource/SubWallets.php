<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\SubWallet;
use PayPetal\Page;

final class SubWallets extends AbstractResource
{
    /**
     * Creates a sub-wallet. Not retried automatically: on an outcome-unknown error, call
     * `subWallets->retrieve($reference)` before trying again.
     *
     * @param array{name: string, reference: string, currency?: string} $params
     */
    public function create(array $params): SubWallet
    {
        $ref = V::required($params['reference'] ?? null, 'reference');
        V::keys($params, ['name', 'reference', 'currency'], $ref);
        $body = ['name' => V::required($params['name'] ?? null, 'name', $ref), 'currency' => V::currency($params['currency'] ?? null, $ref), 'reference' => $ref];

        return $this->call(
            new RequestSpec('POST', '/api/v1/account/subwallet/create', 'unsafe', body: $body, reference: $ref, checkHint: '$client->subWallets->retrieve($reference)'),
            self::wrap(SubWallet::class),
        );
    }

    /** Retrieves a sub-wallet by the reference you gave it (case-insensitive). */
    public function retrieve(string $reference): SubWallet
    {
        return $this->call(
            new RequestSpec('GET', '/api/v1/account/subwallet', 'read', ['recordId' => V::required($reference, 'reference')]),
            self::wrap(SubWallet::class),
        );
    }

    /**
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<SubWallet>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/account/subwallets', SubWallet::class, $params);
    }
}
