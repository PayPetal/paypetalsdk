<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Core Milestone returned by the API.
 *
 * @property-read string $id
 * @property-read string|null $description
 * @property-read string $amount Decimal string.
 * @property-read int $sequence
 * @property-read string $status
 * @property-read string|null $createdAt
 * @property-read string|null $updatedAt
 */
class TrustCoreMilestone extends PayPetalObject
{
}
