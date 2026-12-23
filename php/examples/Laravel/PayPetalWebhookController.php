<?php

// routes/api.php (no CSRF on the api group):
//   Route::post('/webhooks/paypetal', \App\Http\Controllers\PayPetalWebhookController::class);

declare(strict_types=1);

namespace PayPetal\Examples\Laravel;

use Illuminate\Http\Request;
use Illuminate\Http\Response;
use PayPetal\Exception\SignatureVerificationException;
use PayPetal\PayPetalClient;

final class PayPetalWebhookController
{
    public function __construct(private readonly PayPetalClient $paypetal)
    {
    }

    public function __invoke(Request $request): Response
    {
        try {
            // getContent() is the raw body. Never use $request->all() or ->json() for verification.
            $event = $this->paypetal->webhooks->constructEvent($request->getContent(), $request->headers->get('X-PayPetal-Signature'));
        } catch (SignatureVerificationException) {
            return new Response('invalid signature', 400);
        }

        // De-duplicate on $this->paypetal->webhooks->dedupeKey($event), for example with
        // Cache::add($key, true, now()->addDays(7)), then dispatch a queued job and return quickly.
        if ($event->type === 'payment.completed') {
            // $event->data->reference, $event->data->amount (exact decimal string)
        }

        return new Response('ok', 200);
    }
}
