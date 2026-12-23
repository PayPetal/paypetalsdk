<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Milestone returned by the API.
 *
 * @property-read string $id
 * @property-read string|null $milestoneType
 * @property-read string|null $description
 * @property-read string $amount Decimal string.
 * @property-read string $status
 * @property-read string|null $createdAt
 * @property-read string|null $updatedAt
 */
class TrustVaultMilestone extends PayPetalObject
{
}
