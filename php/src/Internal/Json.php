<?php

declare(strict_types=1);

namespace PayPetal\Internal;

/**
 * Exact JSON for money.
 *
 * `json_decode` turns decimals into floats, which can change an amount. This decoder first rewrites every
 * number token in the raw text into a string, so amounts stay exactly as PayPetal sent them. The fields the API
 * defines as integers (page counters, sequence numbers) become `int`.
 *
 * @internal
 */
final class Json
{
    public const INTEGER_KEYS = ['totalElements', 'totalPages', 'pageNumber', 'pageSize', 'sequence', 'milestoneSequence'];

    private const NUMBER = '/\G-?(?:0|[1-9]\d*)(?:\.\d+)?(?:[eE][+-]?\d+)?/';

    /**
     * @throws \JsonException on invalid JSON (including NaN and Infinity)
     */
    public static function decode(string $text): mixed
    {
        $out = '';
        $len = strlen($text);
        $i = 0;
        while ($i < $len) {
            $c = $text[$i];
            if ($c === '"') {
                $start = $i++;
                while ($i < $len && $text[$i] !== '"') {
                    $i += $text[$i] === '\\' ? 2 : 1;
                }
                if ($i >= $len) {
                    throw new \JsonException('Unterminated string');
                }
                $i++;
                $out .= substr($text, $start, $i - $start);
                continue;
            }
            if ($c === '-' || ($c >= '0' && $c <= '9')) {
                if (preg_match(self::NUMBER, $text, $m, 0, $i) !== 1) {
                    throw new \JsonException('Invalid number');
                }
                $i += strlen($m[0]);
                if ($i < $len && (ctype_alnum($text[$i]) || $text[$i] === '.' || $text[$i] === '+' || $text[$i] === '-')) {
                    throw new \JsonException('Invalid number');
                }
                $out .= '"' . self::plain($m[0]) . '"';
                continue;
            }
            $out .= $c;
            $i++;
        }
        $value = json_decode($out, true, 512, JSON_THROW_ON_ERROR);

        return self::integers($value);
    }

    /** Expands exponent notation into a plain decimal string, without floating point. */
    public static function plain(string $n): string
    {
        if (stripos($n, 'e') === false) {
            return $n;
        }
        [$mant, $exp] = preg_split('/[eE]/', $n) ?: [$n, '0'];
        $neg = str_starts_with($mant, '-');
        $mant = ltrim($mant, '-');
        $dot = strpos($mant, '.');
        $int = $dot === false ? $mant : substr($mant, 0, $dot);
        $frac = $dot === false ? '' : substr($mant, $dot + 1);
        $digits = $int . $frac;
        $point = strlen($int) + (int) $exp;
        if ($point <= 0) {
            $res = '0.' . str_repeat('0', -$point) . $digits;
        } elseif ($point >= strlen($digits)) {
            $res = $digits . str_repeat('0', $point - strlen($digits));
        } else {
            $res = substr($digits, 0, $point) . '.' . substr($digits, $point);
        }
        if (str_contains($res, '.')) {
            $res = rtrim(rtrim($res, '0'), '.');
        }
        $res = ltrim($res, '0');
        if ($res === '' || $res[0] === '.') {
            $res = '0' . $res;
        }

        return ($neg && $res !== '0') ? '-' . $res : $res;
    }

    private static function integers(mixed $value): mixed
    {
        if (!is_array($value)) {
            return $value;
        }
        foreach ($value as $k => $v) {
            if (is_array($v)) {
                $value[$k] = self::integers($v);
            } elseif (is_string($k) && is_string($v) && in_array($k, self::INTEGER_KEYS, true)
                && preg_match('/^-?\d+$/', $v) === 1) {
                $value[$k] = (int) $v;
            }
        }

        return $value;
    }

    /** Turns `metadata` sent as a JSON-encoded string into an array. Applied recursively. */
    public static function normalizeMetadata(mixed $value): mixed
    {
        if (!is_array($value)) {
            return $value;
        }
        foreach ($value as $k => $v) {
            if ($k === 'metadata' && is_string($v) && str_starts_with(ltrim($v), '{')) {
                try {
                    $parsed = self::decode($v);
                } catch (\JsonException) {
                    $parsed = null;
                }
                if (is_array($parsed)) {
                    $value[$k] = $parsed;
                }
            } elseif (is_array($v)) {
                $value[$k] = self::normalizeMetadata($v);
            }
        }

        return $value;
    }

    /** Encodes a request body. Empty maps are sent as `{}`. */
    public static function encode(mixed $value): string
    {
        return json_encode(self::objects($value), JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
    }

    private static function objects(mixed $value): mixed
    {
        if ($value instanceof \stdClass) {
            return $value;
        }
        if (!is_array($value)) {
            return $value;
        }
        if ($value !== [] && array_is_list($value)) {
            return array_map(self::objects(...), $value);
        }
        $out = new \stdClass();
        foreach ($value as $k => $v) {
            $out->{(string) $k} = self::objects($v);
        }

        return $out;
    }
}
