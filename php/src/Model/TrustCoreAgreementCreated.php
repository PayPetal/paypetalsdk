<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Core Agreement Created returned by the API.
 *
 * @property-read string|null $paymentUrl
 * @property-read Transaction $data
 * @property-read string $referenceId
 */
class TrustCoreAgreementCreated extends PayPetalObject
{
    protected const NESTED = [
        'data' => Transaction::class,
    ];
}
