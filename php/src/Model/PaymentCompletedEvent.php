<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Webhook payload.
 *
 * @property-read string $timestamp
 * @property-read string $event
 * @property-read string|null $businessId
 * @property-read string $reference
 * @property-read string $transactionId
 * @property-read string|null $currency
 * @property-read string|null $amount Decimal string.
 * @property-read string|null $fee Decimal string.
 * @property-read string|null $merchantCharge Decimal string.
 * @property-read string|null $totalAmount Decimal string.
 * @property-read string $status
 * @property-read string|null $paymentMethod
 * @property-read string|null $operationType
 * @property-read string|null $description
 * @property-read string|null $payer
 * @property-read string|null $redirectUrl
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $createdAt
 */
class PaymentCompletedEvent extends PayPetalObject
{
}
