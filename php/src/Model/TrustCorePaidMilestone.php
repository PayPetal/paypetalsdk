<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Core Paid Milestone returned by the API.
 *
 * @property-read string $milestoneId
 * @property-read int|null $sequence
 * @property-read string|null $description
 * @property-read string|null $amount Decimal string.
 * @property-read string|null $status
 * @property-read string|null $createdAt
 */
class TrustCorePaidMilestone extends PayPetalObject
{
}
