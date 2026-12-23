<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Virtual Account returned by the API.
 *
 * @property-read string $reference
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string $description
 * @property-read string $accountName
 * @property-read string $accountNumber
 * @property-read string $bank
 */
class VirtualAccount extends PayPetalObject
{
}
