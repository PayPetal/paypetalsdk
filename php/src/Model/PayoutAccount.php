<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Payout Account returned by the API.
 *
 * @property-read string $accountName
 * @property-read string $accountNumber
 * @property-read string $bankName
 * @property-read string $bankCode
 * @property-read Customer $customer
 * @property-read string|null $createdAt
 * @property-read string|null $updatedAt
 */
class PayoutAccount extends PayPetalObject
{
    protected const NESTED = [
        'customer' => Customer::class,
    ];
}
