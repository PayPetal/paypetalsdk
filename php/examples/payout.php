<?php

// Send a payout and authorize it with the code PayPetal sends to the business owner.
//   php examples/payout.php 123456

declare(strict_types=1);

namespace PayPetal\Examples\Payout;

use PayPetal\Exception\ConnectionException;
use PayPetal\Exception\PayPetalException;
use PayPetal\PayPetalClient;

require_once __DIR__ . '/../vendor/autoload.php';

function main(PayPetalClient $paypetal, string $code): void
{
    $wallet = $paypetal->payouts->getWallet();
    $account = $paypetal->banks->resolveAccount(['accountNumber' => '0123456789', 'bankCode' => '000013']);
    echo "Paying {$account->accountName} at {$account->bankName}\n";

    // Persist your own reference BEFORE calling, so you can safely retry after a crash.
    $reference = 'vendor-payout-' . (int) (microtime(true) * 1000);
    $payout = $paypetal->payouts->create([
        'sourceId' => $wallet->id,
        'amount' => '15000.00',
        'bankCode' => $account->bankCode,
        'accountNumber' => $account->accountNumber,
        'description' => 'Vendor settlement',
        'reference' => $reference,
    ]);

    if ($payout->status === 'AWAITING_AUTHORIZATION') {
        try {
            $authorized = $paypetal->payouts->authorize($payout->id, $code);
            echo 'Payout is now ', $authorized->status, "\n";
        } catch (PayPetalException $e) {
            if ($e->isOutcomeUnknown()) {
                // Never retry authorize blindly: check where the payout is first.
                $current = $paypetal->payouts->retrieve($payout->id);
                echo 'Authorization outcome was unknown; payout is ', $current->status, "\n";
            } elseif ($e instanceof ConnectionException) {
                echo 'Could not reach PayPetal; nothing was sent: ', $e->getMessage(), "\n";
            } else {
                throw $e;
            }
        }
    }
}

if (get_included_files()[0] === __FILE__) {
    main(new PayPetalClient(['environment' => 'sandbox']), $argv[1] ?? '');
}
