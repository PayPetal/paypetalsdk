<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Release returned by the API.
 *
 * @property-read string $reference
 * @property-read string|null $idempotencyKey
 * @property-read string $status
 * @property-read string $amount Decimal string.
 * @property-read string|null $releasedNow Decimal string.
 * @property-read string|null $releasedAmount Decimal string.
 * @property-read string|null $remainingAmount Decimal string.
 * @property-read string|null $milestoneId
 * @property-read list<TrustVaultMilestone>|null $milestones
 */
class TrustVaultRelease extends PayPetalObject
{
    protected const NESTED = [
        'milestones' => [TrustVaultMilestone::class],
    ];
}
