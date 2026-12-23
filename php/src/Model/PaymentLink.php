<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Payment Link returned by the API.
 *
 * @property-read string $paymentUrl
 * @property-read PaymentDetails $data
 * @property-read string $reference
 */
class PaymentLink extends PayPetalObject
{
    protected const NESTED = [
        'data' => PaymentDetails::class,
    ];
}
