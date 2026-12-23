<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Bank Account Resolution returned by the API.
 *
 * @property-read string $accountName
 * @property-read string $accountNumber
 * @property-read string $bankCode
 * @property-read string $bankName
 * @property-read string|null $bankLogo
 */
class BankAccountResolution extends PayPetalObject
{
}
