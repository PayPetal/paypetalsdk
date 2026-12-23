<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Collection returned by the API.
 *
 * @property-read CollectionAccount $account
 * @property-read CollectionDetails $data
 * @property-read string $reference
 */
class Collection extends PayPetalObject
{
    protected const NESTED = [
        'account' => CollectionAccount::class,
        'data' => CollectionDetails::class,
    ];
}
