<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * A payout. `status` is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED.
 *
 * @property-read string $id
 * @property-read string $reference
 * @property-read string $status
 * @property-read string $sourceType
 * @property-read string $sourceId
 * @property-read string $amount Decimal string.
 * @property-read string $fee Decimal string.
 * @property-read string $stampDuty Decimal string.
 * @property-read string $totalDebit Decimal string.
 * @property-read string $currency
 * @property-read PayoutDestination $destination
 * @property-read string|null $description
 * @property-read bool $authorizationRequired
 * @property-read string|null $authorizationCodeExpiresAt
 * @property-read bool|null $refunded
 * @property-read string|null $failureCode
 * @property-read string|null $failureReason
 * @property-read string $createdAt
 * @property-read string|null $authorizedAt
 * @property-read string|null $completedAt
 */
class Payout extends PayPetalObject
{
    protected const NESTED = [
        'destination' => PayoutDestination::class,
    ];
}
