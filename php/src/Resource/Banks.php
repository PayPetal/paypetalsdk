<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\Bank;
use PayPetal\Model\BankAccountResolution;

final class Banks extends AbstractResource
{
    /**
     * Supported banks and their codes.
     *
     * @return list<Bank>
     */
    public function list(): array
    {
        return $this->call(new RequestSpec('GET', '/api/v1/account/banks', 'read'), self::wrapList(Bank::class));
    }

    /**
     * Looks up the account name. Has no side effects, so it is retried like a read.
     *
     * @param array{accountNumber: string, bankCode: string} $params
     */
    public function resolveAccount(array $params): BankAccountResolution
    {
        V::keys($params, ['accountNumber', 'bankCode']);
        $body = ['accountNumber' => V::accountNumber($params['accountNumber'] ?? null), 'bankCode' => V::bankCode($params['bankCode'] ?? null)];

        return $this->call(new RequestSpec('POST', '/api/v1/account/bank/validate', 'read', body: $body), self::wrap(BankAccountResolution::class));
    }
}
