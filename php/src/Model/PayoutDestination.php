<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Payout Destination returned by the API.
 *
 * @property-read string $bankCode
 * @property-read string $bankName
 * @property-read string $accountNumber
 * @property-read string $accountName
 */
class PayoutDestination extends PayPetalObject
{
}
