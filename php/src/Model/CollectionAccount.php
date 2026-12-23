<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Collection Account returned by the API.
 *
 * @property-read string|null $destinationAccountId
 * @property-read bool $destination
 * @property-read VirtualAccount $account
 */
class CollectionAccount extends PayPetalObject
{
    protected const NESTED = [
        'account' => VirtualAccount::class,
    ];
}
