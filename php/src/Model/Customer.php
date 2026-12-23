<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * A customer.
 *
 * @property-read string $customerId
 * @property-read string $fullname
 * @property-read string $email
 * @property-read string $phoneNumber
 * @property-read string $createdAt
 */
class Customer extends PayPetalObject
{
}
