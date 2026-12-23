<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Agreement returned by the API.
 *
 * @property-read string $idempotencyKey
 * @property-read string $reference
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string|null $fee Decimal string.
 * @property-read string|null $description
 * @property-read string $type
 * @property-read string|null $feePayer
 * @property-read string $status
 * @property-read Customer|null $customer
 * @property-read string|null $redirectUrl
 * @property-read bool|null $assigned
 * @property-read list<TrustVaultMilestone>|null $milestones
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $releasedAmount Decimal string.
 * @property-read string|null $createdAt
 */
class TrustVaultAgreement extends PayPetalObject
{
    protected const NESTED = [
        'customer' => Customer::class,
        'milestones' => [TrustVaultMilestone::class],
    ];
}
