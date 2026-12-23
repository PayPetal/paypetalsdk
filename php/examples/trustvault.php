<?php

// TrustVault escrow: the customer pays into escrow and approves each release with a code.
//   php examples/trustvault.php 654321

declare(strict_types=1);

namespace PayPetal\Examples\TrustVault;

use PayPetal\PayPetalClient;

require_once __DIR__ . '/../vendor/autoload.php';

function main(PayPetalClient $paypetal, string $codeFromCustomer): void
{
    $customer = $paypetal->customers->create(['fullname' => 'Ada Example', 'email' => 'ada@example.com', 'phoneNumber' => '+2348000000001']);

    $created = $paypetal->trustVault->create([
        'customerId' => $customer->customerId,
        'amount' => '20000',
        'type' => 'ONETIME',
        'feePayer' => 'SENDER',
        'description' => 'Apartment deposit',
        'redirectUrl' => 'https://shop.example.com/escrow/done',
    ]);
    echo 'Customer pays here: ', $created->paymentInfo->paymentUrl, " (referenceId {$created->referenceId})\n";

    // Later, once the agreement is PAID and the customer is ready to release:
    $paypetal->trustVault->requestReleaseCode($created->agreement->reference); // the customer receives a code
    $release = $paypetal->trustVault->release($created->agreement->reference, $codeFromCustomer);
    echo 'Released ', $release->releasedNow, ', remaining ', $release->remainingAmount, "\n";
}

if (get_included_files()[0] === __FILE__) {
    main(new PayPetalClient(['environment' => 'sandbox']), $argv[1] ?? '');
}
