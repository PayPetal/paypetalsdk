<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Payment Details returned by the API.
 *
 * @property-read string|null $businessId
 * @property-read string $transactionId
 * @property-read string $reference
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string $fee Decimal string.
 * @property-read string $totalAmount Decimal string.
 * @property-read string $status
 * @property-read string $description
 * @property-read string|null $redirectUrl
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $payer
 */
class PaymentDetails extends PayPetalObject
{
}
