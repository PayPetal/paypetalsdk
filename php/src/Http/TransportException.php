<?php

declare(strict_types=1);

namespace PayPetal\Http;

/**
 * No response was received.
 *
 * - {@see self::NOT_SENT}: the request provably never reached the server (DNS, refused connection, TLS failure).
 * - {@see self::TIMEOUT} and {@see self::RESET}: it may have reached the server.
 *
 * When unsure, use TIMEOUT or RESET: calling something "not sent" lets the SDK retry calls that move money.
 */
final class TransportException extends \RuntimeException
{
    public const NOT_SENT = 'not_sent';
    public const TIMEOUT = 'timeout';
    public const RESET = 'reset';

    /**
     * @param self::NOT_SENT|self::TIMEOUT|self::RESET $kind
     */
    public function __construct(public readonly string $kind, string $message = '')
    {
        parent::__construct($message !== '' ? $message : $kind);
    }
}
