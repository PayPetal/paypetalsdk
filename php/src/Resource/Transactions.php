<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\Transaction;

final class Transactions extends AbstractResource
{
    /** Retrieves a payment or collection by your `reference` or PayPetal's `transactionId`. */
    public function retrieve(string $referenceOrTransactionId): Transaction
    {
        return $this->call(
            new RequestSpec('GET', '/api/v1/transaction/' . V::path($referenceOrTransactionId, 'referenceOrTransactionId'), 'read'),
            self::wrap(Transaction::class),
        );
    }
}
