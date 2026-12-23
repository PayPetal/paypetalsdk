<?php

declare(strict_types=1);

namespace PayPetal\Internal;

use PayPetal\Exception\ValidationException;

/**
 * Local validation. Throws ValidationException before anything is sent.
 *
 * @internal
 */
final class Validate
{
    public const CHECKOUT_REFERENCE = '/^[A-Za-z0-9_.-]{14,64}$/';
    public const PAYOUT_REFERENCE = '/^[A-Za-z0-9_.-]{1,64}$/';
    public const SOURCE_ID = '/^[A-Za-z0-9-]{1,64}$/';
    /** Customer IDs are "cust_" + 14 lower-case letters/digits; any other TrustCore initiator is a sub-wallet. */
    public const CUSTOMER_ID = '/^cust_[a-z0-9]{14}$/';

    public static function fail(?string $param, string $message, ?string $reference = null, string $code = 'invalid_parameter'): ValidationException
    {
        return new ValidationException($message, null, 'validation_error', $code, $param, $reference);
    }

    /** `pp_sdk_` + 32 hex characters (128 random bits): fits every reference rule. */
    public static function generateReference(): string
    {
        return 'pp_sdk_' . bin2hex(random_bytes(16));
    }

    /**
     * Rejects keys the method does not take, so a typo (`redirect_url`) fails loudly instead of being dropped.
     *
     * @param array<array-key, mixed> $params
     * @param list<string>            $allowed
     */
    public static function keys(array $params, array $allowed, ?string $reference = null): void
    {
        foreach (array_keys($params) as $k) {
            if (!in_array($k, $allowed, true)) {
                throw self::fail((string) $k, sprintf('Unknown parameter "%s". Expected one of: %s.', $k, implode(', ', $allowed)), $reference, 'unknown_parameter');
            }
        }
    }

    /** Accepts a decimal string (or a BcMath\Number) with up to 2 places, greater than 0. Floats and ints are rejected. */
    public static function amount(mixed $value, string $param, ?string $reference = null): string
    {
        if (is_object($value) && $value instanceof \Stringable && get_class($value) === 'BcMath\Number') {
            $value = (string) $value;
        }
        if (!is_string($value)) {
            throw self::fail($param, sprintf('%s must be a decimal string such as "2500.00" (floats and ints are not accepted, to avoid rounding).', $param), $reference, 'invalid_amount');
        }
        if (preg_match('/^\d+(\.\d{1,2})?$/', $value) !== 1) {
            throw self::fail($param, sprintf('%s must be a positive amount with up to 2 decimal places, such as "2500.00".', $param), $reference, 'invalid_amount');
        }
        if (trim($value, '0.') === '') {
            throw self::fail($param, sprintf('%s must be greater than 0.', $param), $reference, 'invalid_amount');
        }

        return $value;
    }

    public static function currency(mixed $value, ?string $reference = null): string
    {
        if ($value === null || $value === 'NGN') {
            return 'NGN';
        }
        throw self::fail('currency', 'currency must be "NGN".', $reference, 'invalid_currency');
    }

    public static function required(mixed $value, string $param, ?string $reference = null): string
    {
        if (!is_string($value) || trim($value) === '') {
            throw self::fail($param, sprintf('%s is required.', $param), $reference, 'missing_parameter');
        }

        return $value;
    }

    public static function optional(mixed $value, string $param, ?string $reference = null): ?string
    {
        if ($value === null) {
            return null;
        }
        if (!is_string($value)) {
            throw self::fail($param, sprintf('%s must be a string.', $param), $reference);
        }

        return $value;
    }

    public static function pattern(string $value, string $regex, string $param, string $message, ?string $reference = null): string
    {
        if (preg_match($regex, $value) !== 1) {
            throw self::fail($param, $message, $reference);
        }

        return $value;
    }

    public static function path(mixed $value, string $param): string
    {
        return rawurlencode(self::required($value, $param));
    }

    public static function bankCode(mixed $value, ?string $reference = null): string
    {
        return self::pattern(self::required($value, 'bankCode', $reference), '/^\d{3,6}$/', 'bankCode', 'bankCode must be 3 to 6 digits.', $reference);
    }

    public static function accountNumber(mixed $value, ?string $reference = null): string
    {
        return self::pattern(self::required($value, 'accountNumber', $reference), '/^\d{10}$/', 'accountNumber', 'accountNumber must be 10 digits (NUBAN).', $reference);
    }

    public static function code(#[\SensitiveParameter] mixed $value): string
    {
        // Never echo the code in the message.
        if (!is_string($value) || preg_match('/^\d{6}$/', $value) !== 1) {
            throw self::fail('code', 'code must be the 6-digit code that was sent.');
        }

        return $value;
    }

    public static function url(mixed $value, string $param, ?string $reference): string
    {
        $s = self::required($value, $param, $reference);
        $scheme = parse_url($s, PHP_URL_SCHEME);
        $host = parse_url($s, PHP_URL_HOST);
        if (!in_array($scheme, ['http', 'https'], true) || !is_string($host) || $host === '') {
            throw self::fail($param, sprintf('%s must be an absolute http(s) URL.', $param), $reference);
        }

        return $s;
    }

    /** @return array<array-key, mixed>|null */
    public static function metadata(mixed $value, ?string $reference): ?array
    {
        if ($value === null) {
            return null;
        }
        if (!is_array($value) || ($value !== [] && array_is_list($value))) {
            throw self::fail('metadata', 'metadata must be an associative array.', $reference);
        }

        return $value;
    }

    /**
     * @param array<array-key, mixed> $params
     *
     * @return array<string, int>
     */
    public static function pageParams(array $params): array
    {
        self::keys($params, ['page', 'size']);
        $out = [];
        foreach (['page', 'size'] as $k) {
            if (!array_key_exists($k, $params) || $params[$k] === null) {
                continue;
            }
            if (!is_int($params[$k]) || $params[$k] < 1) {
                throw self::fail($k, sprintf('%s must be an integer of 1 or more.', $k));
            }
            $out[$k] = $params[$k];
        }

        return $out;
    }

    /** @return list<array{amount: string, description?: string}> */
    public static function milestones(mixed $value, string $param, string $reference): array
    {
        if (!is_array($value) || $value === [] || !array_is_list($value)) {
            throw self::fail($param, sprintf('%s must be a non-empty list.', $param), $reference, 'invalid_milestones');
        }
        $out = [];
        foreach ($value as $i => $m) {
            $item = is_array($m) ? $m : [];
            $entry = ['amount' => self::amount($item['amount'] ?? null, sprintf('%s[%d].amount', $param, $i), $reference)];
            if (($item['description'] ?? null) !== null) {
                $entry['description'] = self::required($item['description'], sprintf('%s[%d].description', $param, $i), $reference);
            }
            $out[] = $entry;
        }

        return $out;
    }
}
