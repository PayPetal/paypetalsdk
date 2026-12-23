<?php

declare(strict_types=1);

namespace PayPetal\Model;

use PayPetal\PayPetalObject;

/**
 * Trust Vault Agreement Created returned by the API.
 *
 * @property-read TrustVaultPaymentInfo $paymentInfo
 * @property-read TrustVaultAgreement $agreement
 * @property-read string $referenceId
 */
class TrustVaultAgreementCreated extends PayPetalObject
{
    protected const NESTED = [
        'paymentInfo' => TrustVaultPaymentInfo::class,
        'agreement' => TrustVaultAgreement::class,
    ];
}
