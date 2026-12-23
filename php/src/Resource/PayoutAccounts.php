<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\PayoutAccount;
use PayPetal\Page;

final class PayoutAccounts extends AbstractResource
{
    /**
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<PayoutAccount>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/escrow/payout-accounts', PayoutAccount::class, $params);
    }

    /**
     * Adds a customer's payout bank account. Not retried automatically.
     *
     * @param array{accountNumber: string, bankCode: string} $params
     */
    public function add(string $customerId, array $params): PayoutAccount
    {
        return $this->send('POST', $customerId, $params);
    }

    /**
     * Replaces a customer's payout bank account. Not retried automatically.
     *
     * @param array{accountNumber: string, bankCode: string} $params
     */
    public function update(string $customerId, array $params): PayoutAccount
    {
        return $this->send('PUT', $customerId, $params);
    }

    /** Removes a customer's payout bank account. Returns PayPetal's confirmation message. */
    public function remove(string $customerId): string
    {
        return $this->call(
            new RequestSpec('DELETE', '/api/v1/escrow/payout-accounts/' . V::path($customerId, 'customerId'), 'unsafe', checkHint: '$client->payoutAccounts->list()'),
            self::str(),
        );
    }

    /**
     * @param 'POST'|'PUT'            $method
     * @param array<array-key, mixed> $params
     */
    private function send(string $method, string $customerId, array $params): PayoutAccount
    {
        V::keys($params, ['accountNumber', 'bankCode']);
        $body = ['accountNumber' => V::accountNumber($params['accountNumber'] ?? null), 'bankCode' => V::bankCode($params['bankCode'] ?? null)];

        return $this->call(
            new RequestSpec($method, '/api/v1/escrow/payout-accounts/' . V::path($customerId, 'customerId'), 'unsafe', body: $body, checkHint: '$client->payoutAccounts->list()'),
            self::wrap(PayoutAccount::class),
        );
    }
}
