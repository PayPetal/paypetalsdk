<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Transaction returned by the API.
 *
 * @property-read string $transactionId
 * @property-read string $reference
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string $fee Decimal string.
 * @property-read string|null $otherFee Decimal string.
 * @property-read string $totalAmount Decimal string.
 * @property-read string $status
 * @property-read string|null $completed
 * @property-read string|null $payer
 * @property-read string|null $operationType
 * @property-read string|null $paymentMethod
 * @property-read string|null $paymentType
 * @property-read string|null $description
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $createdAt
 */
class Transaction extends PayPetalObject
{
}
