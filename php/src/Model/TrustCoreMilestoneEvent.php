<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Webhook payload.
 *
 * @property-read string $timestamp
 * @property-read string $event
 * @property-read string|null $businessId
 * @property-read string $reference
 * @property-read string $transactionId
 * @property-read string|null $currency
 * @property-read string|null $amount Decimal string.
 * @property-read string|null $status
 * @property-read string|null $paymentType
 * @property-read Customer|string|null $initiator
 * @property-read Customer|null $counterparty
 * @property-read array<string, mixed>|null $metadata
 * @property-read string|null $description
 * @property-read string|null $merchantChargeAmount Decimal string.
 * @property-read string|null $feePayer
 * @property-read string|null $redirectUrl
 * @property-read string|null $createdAt
 * @property-read bool|null $hasMilestones
 * @property-read list<TrustCorePaidMilestone>|null $milestones
 * @property-read string|null $refundAmount Decimal string.
 * @property-read string|null $merchantChargeRefunded Decimal string.
 * @property-read string|null $agreementStatus
 * @property-read string $milestoneId
 * @property-read string|null $milestoneDescription
 * @property-read string|null $milestoneAmount Decimal string.
 * @property-read int|null $milestoneSequence
 * @property-read string|null $failureReason
 */
class TrustCoreMilestoneEvent extends PayPetalObject
{
    protected const NESTED = [
        'initiator' => Customer::class,
        'counterparty' => Customer::class,
        'milestones' => [TrustCorePaidMilestone::class],
    ];
}
