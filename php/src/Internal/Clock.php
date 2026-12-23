<?php

declare(strict_types=1);

namespace PayPetal\Internal;

/**
 * Time, sleeping and jitter, injectable for tests.
 *
 * @internal
 */
class Clock
{
    /** Seconds since the epoch. */
    public function now(): float
    {
        return microtime(true);
    }

    public function sleep(float $seconds): void
    {
        if ($seconds > 0) {
            usleep((int) round($seconds * 1_000_000));
        }
    }

    /** A random number in [0, 1). */
    public function random(): float
    {
        return random_int(0, PHP_INT_MAX - 1) / PHP_INT_MAX;
    }
}
