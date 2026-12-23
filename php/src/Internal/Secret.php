<?php

declare(strict_types=1);

namespace PayPetal\Internal;

/**
 * Holds a credential so it never appears in var_dump, print_r, var_export, debug_zval_dump, (array) casts,
 * json_encode or serialize output. The value lives in a private static map keyed by this object, and none of
 * those functions show static properties.
 *
 * @internal
 */
final class Secret implements \JsonSerializable
{
    /** @var \WeakMap<Secret, string>|null */
    private static ?\WeakMap $values = null;

    public function __construct(#[\SensitiveParameter] string $value)
    {
        self::$values ??= new \WeakMap();
        self::$values[$this] = $value;
    }

    public function reveal(): string
    {
        return self::$values[$this] ?? '';
    }

    public function __toString(): string
    {
        return '[REDACTED]';
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['value' => '[REDACTED]'];
    }

    public function jsonSerialize(): string
    {
        return '[REDACTED]';
    }

    /** @return array<never> */
    public function __serialize(): array
    {
        throw new \LogicException('Credentials cannot be serialized.');
    }

    private function __clone()
    {
    }
}
