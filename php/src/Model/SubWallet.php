<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Sub Wallet returned by the API.
 *
 * @property-read string $id
 * @property-read string $recordId
 * @property-read string $name
 * @property-read string $currency
 * @property-read string $accountBalance Decimal string.
 * @property-read string $bankName
 * @property-read string $accountNumber
 * @property-read string $accountName
 */
class SubWallet extends PayPetalObject
{
}
