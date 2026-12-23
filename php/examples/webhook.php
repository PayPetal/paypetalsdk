<?php

// Plain-PHP webhook endpoint. Point PayPetal at the URL that serves this file.

declare(strict_types=1);

namespace PayPetal\Examples\Webhook;

use PayPetal\Exception\SignatureVerificationException;
use PayPetal\Model\PaymentCompletedEvent;
use PayPetal\Model\PayoutEvent;
use PayPetal\Model\TrustCoreMilestoneEvent;
use PayPetal\PayPetalClient;
use PayPetal\Webhook\WebhookEvent;

require_once __DIR__ . '/../vendor/autoload.php';

/** @return array{0: int, 1: string} [HTTP status, body] */
function handle(PayPetalClient $paypetal, string $rawBody, ?string $signature, DedupeStore $seen): array
{
    try {
        $event = $paypetal->webhooks->constructEvent($rawBody, $signature);
    } catch (SignatureVerificationException) {
        return [400, 'invalid signature'];
    }
    if (!$seen->firstTime($paypetal->webhooks->dedupeKey($event))) {
        return [200, 'duplicate']; // a redelivery
    }
    process($event); // keep this fast; queue slow work

    return [200, 'ok'];
}

function process(WebhookEvent $event): void
{
    // `$event->data` is typed by event: check the class to get typed properties.
    $data = $event->data;
    if ($data instanceof PaymentCompletedEvent) {
        echo "paid {$data->reference} {$data->amount}\n";        // amount is an exact decimal string
    } elseif ($data instanceof PayoutEvent) {
        echo "payout {$data->reference} {$event->type} {$data->failureCode}\n";
    } elseif ($data instanceof TrustCoreMilestoneEvent) {
        echo "milestone {$event->type} {$data->milestoneId}\n";
    } elseif ($event->type === 'unknown') {
        echo "event newer than this SDK: {$event->eventName}\n";
    }
}

/** Use a durable store in production: a unique database column, or LyteCache add() on a single server. */
final class DedupeStore
{
    /** @var array<string, true> */
    private array $seen = [];

    public function firstTime(string $key): bool
    {
        if (isset($this->seen[$key])) {
            return false;
        }
        $this->seen[$key] = true;

        return true;
    }
}

if (get_included_files()[0] === __FILE__ && PHP_SAPI !== 'cli') {
    $raw = (string) file_get_contents('php://input'); // the exact bytes; never re-encode $_POST or parsed JSON
    $sig = $_SERVER['HTTP_X_PAYPETAL_SIGNATURE'] ?? null;
    [$status, $body] = handle(new PayPetalClient(['environment' => 'sandbox']), $raw, is_string($sig) ? $sig : null, new DedupeStore());
    http_response_code($status);
    echo $body;
}
