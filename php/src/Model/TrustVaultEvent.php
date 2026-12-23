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
 * @property-read string|null $idempotencyKey
 * @property-read string|null $type
 * @property-read string|null $currency
 * @property-read string|null $amount Decimal string.
 * @property-read string|null $releasedNow Decimal string.
 * @property-read string|null $releasedAmount Decimal string.
 * @property-read string|null $remainingAmount Decimal string.
 * @property-read string|null $agreementStatus
 * @property-read string|null $description
 * @property-read string|null $customerId
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $releasedAt
 * @property-read TrustVaultMilestoneSummary|null $milestone
 * @property-read list<TrustVaultMilestoneSummary>|null $milestones
 */
class TrustVaultEvent extends PayPetalObject
{
    protected const NESTED = [
        'milestone' => TrustVaultMilestoneSummary::class,
        'milestones' => [TrustVaultMilestoneSummary::class],
    ];
}
