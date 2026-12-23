<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Payment Info returned by the API.
 *
 * @property-read string $paymentUrl
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string $fee Decimal string.
 * @property-read string $totalAmount Decimal string.
 */
class TrustVaultPaymentInfo extends PayPetalObject
{
}
