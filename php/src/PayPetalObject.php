<?php

declare(strict_types=1);

namespace PayPetal;

/**
 * An object returned by the API. Read-only.
 *
 * - Read fields as properties using the API's own names: `$payout->totalDebit`, or as array keys:
 *   `$payout['totalDebit']`. A field that is absent reads as null.
 * - Money values are strings with the exact digits PayPetal sent (`"2537.50"`). Use bcmath or a decimal
 *   library for arithmetic, never floats.
 * - Fields added to the API after this SDK version are kept and readable the same way.
 * - `raw()` returns the data as received; `toArray()` returns plain nested arrays.
 *
 * @implements \ArrayAccess<string, mixed>
 * @implements \IteratorAggregate<string, mixed>
 */
class PayPetalObject implements \ArrayAccess, \IteratorAggregate, \Countable, \JsonSerializable
{
    /**
     * Fields holding nested objects: `field => Class::class`, or `field => [Class::class]` for lists.
     *
     * @var array<string, class-string<PayPetalObject>|array{0: class-string<PayPetalObject>}>
     */
    protected const NESTED = [];

    /** @var array<string, mixed> */
    private array $values;

    /** @var array<array-key, mixed> */
    private array $raw;

    /**
     * @param array<array-key, mixed> $data
     */
    final public function __construct(array $data = [])
    {
        $this->raw = $data;
        $values = [];
        foreach ($data as $k => $v) {
            $values[(string) $k] = $v;
        }
        foreach (static::NESTED as $field => $class) {
            $v = $values[$field] ?? null;
            if (!is_array($v)) {
                continue;
            }
            if (is_array($class)) {
                if (array_is_list($v)) {
                    $values[$field] = array_map(
                        static fn (mixed $item): mixed => is_array($item) ? new $class[0]($item) : $item,
                        $v,
                    );
                }
            } elseif ($v === [] || !array_is_list($v)) {
                $values[$field] = new $class($v);
            }
        }
        $this->values = $values;
    }

    public function __get(string $name): mixed
    {
        return $this->values[$name] ?? null;
    }

    public function __isset(string $name): bool
    {
        return isset($this->values[$name]);
    }

    public function __set(string $name, mixed $value): void
    {
        throw new \LogicException(static::class . ' is read-only.');
    }

    public function __unset(string $name): void
    {
        throw new \LogicException(static::class . ' is read-only.');
    }

    public function offsetExists(mixed $offset): bool
    {
        return isset($this->values[(string) $offset]);
    }

    public function offsetGet(mixed $offset): mixed
    {
        return $this->values[(string) $offset] ?? null;
    }

    public function offsetSet(mixed $offset, mixed $value): void
    {
        throw new \LogicException(static::class . ' is read-only.');
    }

    public function offsetUnset(mixed $offset): void
    {
        throw new \LogicException(static::class . ' is read-only.');
    }

    /** True if the API sent this field (even as null). */
    public function has(string $field): bool
    {
        return array_key_exists($field, $this->values);
    }

    /** @return list<string> */
    public function keys(): array
    {
        return array_keys($this->values);
    }

    /** @return \ArrayIterator<string, mixed> */
    public function getIterator(): \ArrayIterator
    {
        return new \ArrayIterator($this->values);
    }

    public function count(): int
    {
        return count($this->values);
    }

    /** @return array<array-key, mixed> The data exactly as received. */
    public function raw(): array
    {
        return $this->raw;
    }

    /** @return array<string, mixed> Plain nested arrays. */
    public function toArray(): array
    {
        $out = [];
        foreach ($this->values as $k => $v) {
            $out[$k] = self::plainValue($v);
        }

        return $out;
    }

    /** @return array<string, mixed> */
    public function jsonSerialize(): array
    {
        return $this->toArray();
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return $this->values;
    }

    private static function plainValue(mixed $v): mixed
    {
        return match (true) {
            $v instanceof PayPetalObject => $v->toArray(),
            is_array($v) => array_map(self::plainValue(...), $v),
            default => $v,
        };
    }
}
