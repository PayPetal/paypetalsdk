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
 * @property-read string $id
 * @property-read string $reference
 * @property-read string $status
 * @property-read string|null $sourceType
 * @property-read string|null $sourceId
 * @property-read string $amount Decimal string.
 * @property-read string|null $fee Decimal string.
 * @property-read string|null $stampDuty Decimal string.
 * @property-read string|null $totalDebit Decimal string.
 * @property-read string|null $currency
 * @property-read PayoutDestination|null $destination
 * @property-read string|null $description
 * @property-read bool|null $authorizationRequired
 * @property-read bool|null $refunded
 * @property-read string|null $failureCode
 * @property-read string|null $failureReason
 * @property-read string|null $createdAt
 * @property-read string|null $authorizedAt
 * @property-read string|null $completedAt
 */
class PayoutEvent extends PayPetalObject
{
    protected const NESTED = [
        'destination' => PayoutDestination::class,
    ];
}
