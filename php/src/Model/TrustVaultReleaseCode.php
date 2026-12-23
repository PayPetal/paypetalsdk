<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Release Code returned by the API.
 *
 * @property-read string|null $message
 * @property-read string|null $releaseAmount Decimal string.
 * @property-read string|null $milestoneId
 */
class TrustVaultReleaseCode extends PayPetalObject
{
}
