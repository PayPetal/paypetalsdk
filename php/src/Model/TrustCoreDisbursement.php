<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Core Disbursement returned by the API.
 *
 * @property-read string $reference
 * @property-read string|null $transactionId
 * @property-read string $currency
 * @property-read string $amount Decimal string.
 * @property-read string|null $merchantChargeAmount Decimal string.
 * @property-read string|null $description
 * @property-read Customer|null $payerCustomer
 * @property-read Customer|null $receiverCustomer
 * @property-read string $status
 * @property-read string|null $feePayer
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $redirectUrl
 * @property-read string|null $payoutStatus
 * @property-read string|null $refundStatus
 * @property-read list<TrustCoreMilestone>|null $milestones
 * @property-read string|null $createdAt
 * @property-read string|null $payoutAmount Decimal string.
 * @property-read string|null $refundAmount Decimal string.
 * @property-read string|null $merchantChargeRefunded Decimal string.
 */
class TrustCoreDisbursement extends PayPetalObject
{
    protected const NESTED = [
        'payerCustomer' => Customer::class,
        'receiverCustomer' => Customer::class,
        'milestones' => [TrustCoreMilestone::class],
    ];
}
