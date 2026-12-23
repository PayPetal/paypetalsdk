<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Milestone Summary returned by the API.
 *
 * @property-read string $milestoneId
 * @property-read string|null $description
 * @property-read string|null $milestoneType
 * @property-read string|null $value Decimal string.
 * @property-read string|null $amount Decimal string.
 * @property-read string|null $status
 */
class TrustVaultMilestoneSummary extends PayPetalObject
{
}
