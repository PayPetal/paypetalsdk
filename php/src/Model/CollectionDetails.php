<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Collection Details returned by the API.
 *
 * @property-read string $transactionId
 * @property-read string $reference
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string $fee Decimal string.
 * @property-read string $totalAmount Decimal string.
 * @property-read string $status
 * @property-read string $description
 * @property-read array<string, mixed>|null $metadata
 */
class CollectionDetails extends PayPetalObject
{
}
