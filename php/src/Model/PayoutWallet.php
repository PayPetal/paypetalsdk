<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Payout Wallet returned by the API.
 *
 * @property-read string $id
 * @property-read string $balance Decimal string.
 * @property-read string $currency
 */
class PayoutWallet extends PayPetalObject
{
}
