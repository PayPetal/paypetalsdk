<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\Payout;
use PayPetal\Model\PayoutWallet;
use PayPetal\Page;

final class Payouts extends AbstractResource
{
    /**
     * Sends money to a bank account. Safe to retry: the same `reference` returns the original payout and never
     * pays twice, so the SDK retries timeouts and server errors with the reference it pinned.
     *
     * If `authorizationRequired` is true, pass the 6-digit code sent to the business owner to {@see authorize()}.
     *
     * @param array{sourceId: string, amount: string, bankCode: string, accountNumber: string, description?: string, reference?: string} $params
     */
    public function create(array $params): Payout
    {
        $given = $params['reference'] ?? null;
        $ref = $given === null
            ? V::generateReference()
            : V::pattern(V::required($given, 'reference'), V::PAYOUT_REFERENCE, 'reference', 'reference must be up to 64 characters: letters, digits, "-", "_" or ".".', is_string($given) ? $given : null);
        V::keys($params, ['sourceId', 'amount', 'bankCode', 'accountNumber', 'description', 'reference'], $ref);
        $body = [
            'sourceId' => V::pattern(V::required($params['sourceId'] ?? null, 'sourceId', $ref), V::SOURCE_ID, 'sourceId', 'sourceId must be your payout wallet id or a sub-wallet id.', $ref),
            'amount' => V::amount($params['amount'] ?? null, 'amount', $ref),
            'bankCode' => V::bankCode($params['bankCode'] ?? null, $ref),
            'accountNumber' => V::accountNumber($params['accountNumber'] ?? null, $ref),
            'reference' => $ref,
        ];
        $desc = V::optional($params['description'] ?? null, 'description', $ref);
        if ($desc !== null) {
            if (preg_match_all('/./su', $desc) > 100) {
                throw V::fail('description', 'description must be at most 100 characters.', $ref);
            }
            $body['description'] = $desc;
        }

        return $this->call(
            new RequestSpec('POST', '/api/v1/payouts', 'idempotent', body: $body, reference: $ref, checkHint: '$client->payouts->list(), or retry payouts->create with the same reference'),
            self::wrap(Payout::class),
        );
    }

    public function retrieve(string $id): Payout
    {
        return $this->call(new RequestSpec('GET', '/api/v1/payouts/' . V::path($id, 'id'), 'read'), self::wrap(Payout::class));
    }

    /**
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<Payout>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/payouts', Payout::class, $params);
    }

    /**
     * Authorizes a payout with the 6-digit code. Never retried automatically: on an outcome-unknown error, call
     * {@see retrieve()} to see whether it moved past AWAITING_AUTHORIZATION.
     */
    public function authorize(string $id, #[\SensitiveParameter] string $code): Payout
    {
        return $this->call(
            new RequestSpec('POST', '/api/v1/payouts/' . V::path($id, 'id') . '/authorize', 'unsafe', body: ['code' => V::code($code)], checkHint: '$client->payouts->retrieve($id)'),
            self::wrap(Payout::class),
        );
    }

    /** Sends a new authorization code. Never retried automatically. */
    public function resendCode(string $id): Payout
    {
        return $this->call(
            new RequestSpec('POST', '/api/v1/payouts/' . V::path($id, 'id') . '/resend-code', 'unsafe', checkHint: '$client->payouts->retrieve($id)'),
            self::wrap(Payout::class),
        );
    }

    /** Your payout wallet. Its `id` is a valid `sourceId`. */
    public function getWallet(): PayoutWallet
    {
        return $this->call(new RequestSpec('GET', '/api/v1/account/payout-wallet', 'read'), self::wrap(PayoutWallet::class));
    }
}
