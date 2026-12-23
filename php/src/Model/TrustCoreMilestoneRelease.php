<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Core Milestone Release returned by the API.
 *
 * @property-read TrustCoreMilestone $milestone
 * @property-read bool $agreementCompleted
 */
class TrustCoreMilestoneRelease extends PayPetalObject
{
    protected const NESTED = [
        'milestone' => TrustCoreMilestone::class,
    ];
}
