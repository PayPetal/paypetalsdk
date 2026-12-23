<?php

declare(strict_types=1);

namespace PayPetal\Webhook;

use PayPetal\PayPetalObject;

/**
 * A verified webhook.
 *
 * `type` is the event name (`payment.completed`, `payout.failed`, ...), or `unknown` for events newer than this
 * SDK; `eventName` always holds the name PayPetal sent. `data` is the typed payload
 * ({@see \PayPetal\Model\PayoutEvent} and so on), or a plain {@see PayPetalObject} for unknown events.
 */
final class WebhookEvent
{
    public const TYPES = [
        'payment.completed',
        'trustcore.payment.paid',
        'trustcore.payment.completed',
        'trustcore.payment.refund',
        'trustcore.milestone.released',
        'trustcore.milestone.failed',
        'trustvault.milestone.released',
        'trustvault.payment.completed',
        'payout.successful',
        'payout.failed',
    ];

    public function __construct(
        public readonly string $type,
        public readonly PayPetalObject $data,
        public readonly string $eventName,
    ) {
    }
}
