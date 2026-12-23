<?php

// Create a payment link and check the transaction.
//   PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=... php examples/quickstart.php

declare(strict_types=1);

namespace PayPetal\Examples\Quickstart;

use PayPetal\PayPetalClient;

require_once __DIR__ . '/../vendor/autoload.php';

function main(PayPetalClient $paypetal): void
{
    $link = $paypetal->payments->create([
        'amount' => '2500.00',             // naira, as a string; floats are rejected
        'description' => 'Order #1001',
        'redirectUrl' => 'https://shop.example.com/orders/1001',
    ]);
    echo 'Send your customer to: ', $link->paymentUrl, "\n";
    echo 'Store this reference with the order: ', $link->reference, "\n";

    $txn = $paypetal->transactions->retrieve($link->reference);
    echo 'Transaction status: ', $txn->status, "\n";
}

if (get_included_files()[0] === __FILE__) {
    main(new PayPetalClient(['environment' => 'sandbox']));
}
