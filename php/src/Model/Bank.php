<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Bank returned by the API.
 *
 * @property-read string $name
 * @property-read string $code
 * @property-read string|null $logoUrl
 */
class Bank extends PayPetalObject
{
}
