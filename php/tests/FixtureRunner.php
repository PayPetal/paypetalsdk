<?php

declare(strict_types=1);

namespace PayPetal\Tests;

use PayPetal\ApiResponse;
use PayPetal\Exception\PayPetalException;
use PayPetal\Exception\RateLimitException;
use PayPetal\Exception\SignatureVerificationException;
use PayPetal\Http\Transport;
use PayPetal\Http\TransportException;
use PayPetal\Http\TransportResponse;
use PayPetal\Internal\Clock;
use PayPetal\Page;
use PayPetal\PayPetalClient;
use PayPetal\PayPetalObject;
use PayPetal\Webhook\Webhook;
use PayPetal\Webhook\WebhookEvent;
use Psr\Log\AbstractLogger;

/**
 * Runs the shared fixtures (tests/fixtures, synced from spec/fixtures). See tests/fixtures/README.md.
 *
 * PHP runs one call at a time, so "concurrent" steps run their calls one after another; the fixture still
 * proves they share one login. "awaitConcurrent" is then a no-op.
 */
final class FixtureRunner
{
    public const BASE = ['sandbox' => 'https://sandbox.paypetalhq.xyz', 'production' => 'https://connect.paypetal.co'];

    /** @var list<string> */
    public array $failures = [];
    /** @var array<string, mixed> */
    private array $captures = [];

    /** @return list<string> */
    public static function fixtures(): array
    {
        $out = [];
        $it = new \RecursiveIteratorIterator(new \RecursiveDirectoryIterator(__DIR__ . '/fixtures', \FilesystemIterator::SKIP_DOTS));
        foreach ($it as $f) {
            /** @var \SplFileInfo $f */
            if (str_ends_with($f->getFilename(), '.json')) {
                $out[] = $f->getPathname();
            }
        }
        sort($out);

        return $out;
    }

    public function fail(string $msg): void
    {
        $this->failures[] = $msg;
    }

    // ------------------------------------------------------------------ matching

    public function match(mixed $expected, mixed $actual, string $path, bool $exact = false): void
    {
        if (is_string($expected) && str_starts_with($expected, '$')) {
            if ($expected === '$any') {
                if ($actual === null) {
                    $this->fail("$path: expected a value");
                }

                return;
            }
            if ($expected === '$absent') {
                if ($actual !== null) {
                    $this->fail("$path: expected absent, got " . self::show($actual));
                }

                return;
            }
            if ($expected === '$ref') {
                if (!is_string($actual) || preg_match('/^pp_sdk_[0-9a-f]{32}$/', $actual) !== 1) {
                    $this->fail("$path: expected generated reference, got " . self::show($actual));
                }

                return;
            }
            if (str_starts_with($expected, '$capture:')) {
                $this->captures[substr($expected, 9)] = $actual;

                return;
            }
            if (str_starts_with($expected, '$same:')) {
                $want = $this->captures[substr($expected, 6)] ?? null;
                if ($want === null || $want !== $actual) {
                    $this->fail("$path: expected " . self::show($want) . " ($expected), got " . self::show($actual));
                }

                return;
            }
        }
        if (is_array($expected) && array_key_exists('$decimal', $expected)) {
            if (is_float($actual) || is_bool($actual)) {
                $this->fail("$path: money must not be a float/bool (got " . self::show($actual) . ')');

                return;
            }
            $got = is_int($actual) ? (string) $actual : (is_string($actual) && is_numeric($actual) ? $actual : null);
            if ($got === null || self::normDecimal($got) !== self::normDecimal((string) $expected['$decimal'])) {
                $this->fail("$path: expected decimal {$expected['$decimal']}, got " . self::show($actual));
            }

            return;
        }
        if ($expected === []) {
            // Fixtures decode `{}` and `[]` alike: an empty list must match an empty list; an empty object
            // matches any object (subset), or an empty one in exact mode.
            if ($actual instanceof PayPetalObject) {
                if ($exact && count($actual) > 0) {
                    $this->fail("$path: expected {}, got " . self::show($actual));
                }

                return;
            }
            if ($actual instanceof Page) {
                $actual = $actual->data;
            }
            if (!is_array($actual) || (array_is_list($actual) && $actual !== []) || ($exact && $actual !== [])) {
                $this->fail("$path: expected empty, got " . self::show($actual));
            }

            return;
        }
        if (is_array($expected) && array_is_list($expected)) {
            $list = $actual instanceof Page ? $actual->data : $actual;
            if (!is_array($list) || ($list !== [] && !array_is_list($list))) {
                $this->fail("$path: expected list, got " . self::show($actual));

                return;
            }
            if (count($list) !== count($expected)) {
                $this->fail("$path: expected " . count($expected) . ' items, got ' . count($list));

                return;
            }
            foreach ($expected as $i => $e) {
                $this->match($e, $list[$i], "{$path}[$i]", $exact);
            }

            return;
        }
        if (is_array($expected)) {
            if ($actual instanceof PayPetalObject) {
                $keys = $actual->keys();
                $get = static fn (string $k): mixed => $actual[$k];
            } elseif (is_array($actual)) {
                $keys = array_map('strval', array_keys($actual));
                $get = static fn (string $k): mixed => $actual[$k] ?? null;
            } else {
                $this->fail("$path: expected object, got " . self::show($actual));

                return;
            }
            foreach ($expected as $k => $ev) {
                $k = (string) $k;
                if ($ev === '$absent') {
                    if (in_array($k, $keys, true) && $get($k) !== null) {
                        $this->fail("$path.$k: expected absent");
                    }
                    continue;
                }
                if (!in_array($k, $keys, true)) {
                    $this->fail("$path.$k: missing");
                    continue;
                }
                $this->match($ev, $get($k), "$path.$k", $exact);
            }
            if ($exact) {
                foreach (array_diff($keys, array_map('strval', array_keys($expected))) as $k) {
                    $this->fail("$path.$k: unexpected key");
                }
            }

            return;
        }
        if ($expected !== $actual) {
            // JSON numbers in fixtures decode as int/float; the SDK keeps integer fields as int.
            if (is_int($expected) && is_float($actual) && (float) $expected === $actual) {
                return;
            }
            $this->fail("$path: expected " . self::show($expected) . ', got ' . self::show($actual));
        }
    }

    private static function normDecimal(string $s): string
    {
        $neg = str_starts_with($s, '-');
        $s = ltrim($s, '-+');
        [$int, $frac] = array_pad(explode('.', $s, 2), 2, '');
        $int = ltrim($int, '0');
        $frac = rtrim($frac, '0');
        $out = ($int === '' ? '0' : $int) . ($frac === '' ? '' : '.' . $frac);

        return ($neg && $out !== '0') ? '-' . $out : $out;
    }

    public static function show(mixed $v): string
    {
        if ($v instanceof PayPetalObject) {
            return get_class($v) . json_encode($v->toArray());
        }
        if ($v instanceof Page) {
            return 'Page(' . count($v->data) . ')';
        }

        return (string) json_encode($v, JSON_UNESCAPED_SLASHES | JSON_PRESERVE_ZERO_FRACTION);
    }

    // ------------------------------------------------------------------ api fixtures

    /**
     * @param array<string, mixed> $fx
     *
     * @return list<string>
     */
    public function runApi(#[\SensitiveParameter] array $fx): array
    {
        foreach (array_keys($_ENV + $_SERVER + getenv()) as $k) {
            if (str_starts_with((string) $k, 'PAYPETAL_')) {
                unset($_ENV[$k], $_SERVER[$k]);
                putenv((string) $k);
            }
        }
        /** @var array<string, mixed> $config */
        $config = $fx['config'] ?? [];
        $env = $config['environment'] ?? null;
        $baseUrl = is_string($config['baseUrl'] ?? null) ? $config['baseUrl'] : (self::BASE[is_string($env) ? $env : ''] ?? 'https://invalid.example');
        $clock = new FakeClock(self::iso(is_string($config['now'] ?? null) ? $config['now'] : '2027-01-01T00:00:00Z'));
        $server = new MockServer($this, $baseUrl);
        $logger = new CaptureLogger();

        $opts = ['clock' => $clock, 'transport' => MockTransportProxy::for($server), 'logger' => $logger];
        foreach (['environment', 'appId', 'secretKey', 'baseUrl', 'maxRetries', 'maxRetryAfter'] as $k) {
            if (array_key_exists($k, $config)) {
                $opts[$k] = $config[$k];
            }
        }
        if (isset($config['timeoutMs'])) {
            $opts['timeout'] = $config['timeoutMs'] / 1000;
        }
        $secrets = [];
        if (is_string($config['secretKey'] ?? null)) {
            $secrets[] = $config['secretKey'];
            if (is_string($config['appId'] ?? null)) {
                $secrets[] = base64_encode($config['secretKey'] . ':' . $config['appId']);
            }
        }
        /** @var list<\Throwable> $errors */
        $errors = [];
        $client = null;

        foreach ($fx['steps'] ?? [] as $i => $s) {
            $where = 'step ' . ($i + 1);
            if (!empty($s['construct'])) {
                try {
                    new PayPetalClient($opts);
                    $this->fail("$where: construction should have failed");
                } catch (PayPetalException $err) {
                    $errors[] = $err;
                    $this->checkOutcome(['error' => $err], $s['expect'], $where);
                }
                continue;
            }
            if ($client === null) {
                try {
                    $client = new PayPetalClient($opts);
                } catch (PayPetalException $err) {
                    $this->fail("$where: construction failed: " . $err->getMessage());
                    break;
                }
            }
            if (isset($s['advanceSeconds']) && !isset($s['call']) && !isset($s['concurrent'])) {
                $clock->t += $s['advanceSeconds'];
                continue;
            }
            if (!empty($s['inspectClient'])) {
                foreach ($s['expect']['notContains'] as $bad) {
                    foreach (self::forms($client) as $form) {
                        if (str_contains($form, $bad)) {
                            $this->fail("$where: client form exposes a secret");
                        }
                    }
                }
                continue;
            }
            $server->load($s['exchanges'] ?? []);
            $clock->sleeps = [];
            $expect = $s['expect'] ?? [];
            if (isset($s['concurrent'])) {
                foreach ($s['concurrent'] as $j => $c) {
                    $out = $this->runCall($client, $c);
                    if (isset($out['error'])) {
                        $errors[] = $out['error'];
                    }
                    $this->checkOutcome($out, $c['expect'], "$where." . ($j + 1));
                }
            } else {
                foreach ($s['args'] ?? [] as $a) {
                    if (is_string($a) && preg_match('/^\d{6}$/', $a) === 1 && preg_match('/authorize|release/i', $s['call']) === 1) {
                        $secrets[] = $a;
                    }
                }
                $out = $this->runCall($client, $s);
                if (isset($out['error'])) {
                    $errors[] = $out['error'];
                }
                $this->checkOutcome($out, $expect, $where);
                $this->checkSleeps($clock->sleeps, $expect, $where);
                if (isset($expect['captured'])) {
                    $this->match($expect['captured'], $this->captures, "$where captured");
                }
                if (is_string($expect['baseUrl'] ?? null)) {
                    foreach ($server->urls as $u) {
                        if (!str_starts_with($u, $expect['baseUrl'] . '/')) {
                            $this->fail("$where: request went to $u");
                        }
                    }
                }
            }
            $server->assertAllUsed($where);
        }

        $sources = ['logs' => implode("\n", $logger->lines)];
        foreach ($errors as $n => $e) {
            $sources["error$n message"] = $e->getMessage();
            $sources["error$n string"] = (string) $e;
            $sources["error$n trace"] = $e->getTraceAsString();
            $sources["error$n print_r"] = print_r($e, true);
            $sources["error$n var_export"] = var_export($e, true);
            $sources["error$n raw"] = (string) json_encode($e instanceof PayPetalException ? $e->getRaw() : null);
        }
        if ($client !== null) {
            foreach (self::forms($client) as $n => $form) {
                $sources["client form $n"] = $form;
            }
        }
        foreach (array_merge($secrets, $server->tokens) as $secret) {
            // A 6-digit code may legitimately occur inside a longer number (account 0123456789), so codes
            // match only as a standalone digit run.
            $pattern = preg_match('/^\d{6}$/', $secret) === 1 ? '/(?<!\d)' . $secret . '(?!\d)/' : '/' . preg_quote($secret, '/') . '/';
            foreach ($sources as $label => $src) {
                if (preg_match($pattern, $src) === 1) {
                    $at = (int) strpos($src, $secret);
                    $context = str_replace($secret, '***', substr($src, max(0, $at - 300), 320));
                    $this->fail('secret leak: ' . substr($secret, 0, 6) . "... found in $label near: " . preg_replace('/\s+/', ' ', $context));
                }
            }
        }

        return $this->failures;
    }

    /** @return list<string> */
    public static function forms(PayPetalClient $client): array
    {
        ob_start();
        var_dump($client);
        debug_zval_dump($client);
        $dumped = (string) ob_get_clean();

        return [(string) $client, print_r($client, true), var_export($client, true), (string) json_encode($client), $dumped, print_r((array) $client, true)];
    }

    /**
     * @param array<string, mixed> $s
     *
     * @return array{result?: mixed, response?: array<string, mixed>, error?: \Throwable, type_error?: \TypeError}
     */
    private function runCall(PayPetalClient $client, #[\SensitiveParameter] array $s): array
    {
        [$resource, $method] = explode('.', (string) $s['call']);
        $args = $s['args'] ?? [];
        try {
            $target = $client->{$resource};
            if (!empty($s['withResponse'])) {
                $res = $target->withResponse()->{$method}(...$args);
                \assert($res instanceof ApiResponse);

                return ['result' => $res->data, 'response' => ['status' => $res->status, 'headers' => $res->headers]];
            }
            $out = $target->{$method}(...$args);
            if (!empty($s['iterate'])) {
                \assert($out instanceof Page);

                return ['result' => iterator_to_array($out->autoPagingIterator(), false)];
            }
            if ($out instanceof Page) {
                return ['result' => ['data' => $out->data, 'page' => $out->page, 'size' => $out->size, 'totalPages' => $out->totalPages,
                    'totalElements' => $out->totalElements, 'hasNextPage' => $out->hasNextPage()]];
            }

            return ['result' => $out];
        } catch (PayPetalException $e) {
            return ['error' => $e];
        } catch (\TypeError $e) {
            return ['type_error' => $e];
        }
    }

    /**
     * @param array<string, mixed> $out
     * @param array<string, mixed> $expect
     */
    private function checkOutcome(array $out, array $expect, string $where): void
    {
        if (isset($out['type_error'])) {
            if (empty($expect['staticRejectionAllowed'])) {
                $this->fail("$where: unexpected TypeError: " . $out['type_error']->getMessage());
            }

            return;
        }
        if (isset($expect['error'])) {
            $err = $out['error'] ?? null;
            if (!$err instanceof PayPetalException) {
                $this->fail("$where: expected " . json_encode($expect['error']) . ', but the call succeeded with ' . self::show($out['result'] ?? null));

                return;
            }
            $want = $expect['error'];
            $cls = $want['class'] ?? null;
            unset($want['class']);
            if ($cls !== null) {
                $phpClass = str_replace('Error', 'Exception', $cls);
                if ((new \ReflectionClass($err))->getShortName() !== $phpClass) {
                    $this->fail("$where: expected $phpClass, got " . get_class($err) . ': ' . $err->getMessage());
                }
            }
            foreach ($want['messageNotContains'] ?? [] as $secret) {
                if (str_contains($err->getMessage(), $secret) || str_contains((string) $err, $secret) || str_contains((string) json_encode($err->getRaw()), $secret)) {
                    $this->fail("$where: error exposes " . substr($secret, 0, 6) . '...');
                }
            }
            unset($want['messageNotContains']);
            $actual = [];
            foreach (array_keys($want) as $k) {
                $actual[$k] = match ($k) {
                    'httpStatus' => $err->getHttpStatus(),
                    'type' => $err->getType(),
                    'code' => $err->getErrorCode(),
                    'param' => $err->getParam(),
                    'reference' => $err->getReference(),
                    'outcomeUnknown' => $err->isOutcomeUnknown(),
                    'retryAfter' => $err instanceof RateLimitException ? $err->getRetryAfter() : null,
                    'headers' => $err->getHeaders(),
                    default => '<unknown field ' . $k . '>',
                };
            }
            $this->match($want, $actual, "$where error");

            return;
        }
        if (isset($out['error'])) {
            $this->fail("$where: unexpected " . get_class($out['error']) . ': ' . $out['error']->getMessage());

            return;
        }
        if (array_key_exists('result', $expect)) {
            $this->match($expect['result'], $out['result'] ?? null, "$where result");
        }
        if (isset($expect['response'])) {
            $this->match($expect['response'], $out['response'] ?? null, "$where response");
        }
    }

    /**
     * @param list<float>          $sleeps
     * @param array<string, mixed> $expect
     */
    private function checkSleeps(array $sleeps, array $expect, string $where): void
    {
        $ms = array_map(static fn (float $s): int => (int) round($s * 1000), $sleeps);
        if (array_key_exists('sleepsMs', $expect) && $expect['sleepsMs'] !== $ms) {
            $this->fail("$where: expected sleeps " . json_encode($expect['sleepsMs']) . ', got ' . json_encode($ms));
        }
        if (array_key_exists('sleepsCount', $expect) && count($ms) !== $expect['sleepsCount']) {
            $this->fail("$where: expected {$expect['sleepsCount']} sleeps, got " . count($ms));
        }
        $cap = $expect['maxSleepMs'] ?? 60_000;
        foreach ($ms as $m) {
            if ($m < 0 || $m > $cap) {
                $this->fail("$where: sleep {$m}ms outside [0, $cap]");
            }
        }
    }

    public static function iso(string $ts): float
    {
        return (float) (new \DateTimeImmutable($ts))->format('U.u');
    }

    // ------------------------------------------------------------------ webhook fixtures

    /**
     * @param array<string, mixed> $fx
     *
     * @return list<string>
     */
    public function runWebhooks(#[\SensitiveParameter] array $fx): array
    {
        foreach ($fx['cases'] ?? [] as $c) {
            $where = $c['name'];
            $raw = $c['rawBody'];
            $expect = $c['expect'];
            $options = $c['options'] ?? [];
            $tolerance = $options['toleranceSeconds'] ?? null;
            $now = isset($options['now']) ? (static fn (): float => self::iso($options['now'])) : null;
            if (array_key_exists('verifySignature', $expect)) {
                $got = Webhook::verifySignature($raw, $c['signature'], $c['secrets']);
                if ($got !== $expect['verifySignature']) {
                    $this->fail("$where: verifySignature returned " . var_export($got, true));
                }
            }
            try {
                $ev = Webhook::constructEvent($raw, $c['signature'], $c['secrets'], $tolerance, $now);
            } catch (SignatureVerificationException $err) {
                if (!isset($expect['error'])) {
                    $this->fail("$where: unexpected " . get_class($err) . ': ' . $err->getMessage());
                    continue;
                }
                $want = $expect['error'];
                $cls = $want['class'] ?? null;
                unset($want['class']);
                if ($cls !== null && (new \ReflectionClass($err))->getShortName() !== str_replace('Error', 'Exception', $cls)) {
                    $this->fail("$where: expected $cls, got " . get_class($err));
                }
                $actual = [];
                foreach (array_keys($want) as $k) {
                    $actual[$k] = $k === 'code' ? $err->getErrorCode() : ($k === 'param' ? $err->getParam() : '<unknown>');
                }
                $this->match($want, $actual, "$where error");
                foreach ($c['secrets'] as $s) {
                    if (str_contains((string) $err, $s) || str_contains(var_export($err, true), $s) || str_contains(print_r($err, true), $s)) {
                        $this->fail("$where: error exposes the secret");
                    }
                }
                continue;
            }
            if (isset($expect['error'])) {
                $this->fail("$where: expected " . json_encode($expect['error']) . ", got event {$ev->type}");
                continue;
            }
            if (isset($expect['type']) && $ev->type !== $expect['type']) {
                $this->fail("$where: type {$ev->type}");
            }
            if (isset($expect['eventName']) && ($ev->type !== 'unknown' || $ev->eventName !== $expect['eventName'])) {
                $this->fail("$where: eventName {$ev->eventName}");
            }
            if (isset($expect['dedupeKey']) && Webhook::dedupeKey($ev) !== $expect['dedupeKey']) {
                $this->fail("$where: dedupeKey " . Webhook::dedupeKey($ev));
            }
            if (isset($expect['data'])) {
                $this->match($expect['data'], $ev->data, "$where data");
            }
            \assert($ev instanceof WebhookEvent);
        }

        return $this->failures;
    }
}

/** Matches requests against the step's exchanges and replays their responses. */
final class MockServer implements Transport
{
    /** @var list<array<string, mixed>> */
    private array $exchanges = [];
    /** @var list<string> */
    public array $urls = [];
    /** @var list<string> */
    public array $tokens = [];

    public function __construct(private readonly FixtureRunner $ctx, private readonly string $baseUrl)
    {
    }

    /** @param list<array<string, mixed>> $exchanges */
    public function load(array $exchanges): void
    {
        $this->exchanges = array_map(static fn (array $e): array => $e + ['used' => false], $exchanges);
        $this->urls = [];
        foreach ($this->exchanges as $e) {
            $tok = $e['response']['body']['responseData']['accessToken'] ?? null;
            if (is_string($tok)) {
                $this->tokens[] = $tok;
            }
        }
    }

    public function send(string $method, string $url, #[\SensitiveParameter] array $headers, #[\SensitiveParameter] ?string $body, float $timeoutSeconds): TransportResponse
    {
        $this->urls[] = $url;
        if (!str_starts_with($url, $this->baseUrl . '/')) {
            $this->ctx->fail("request to unexpected host: $url");
        }
        $parts = parse_url($url);
        $path = $parts['path'] ?? '';
        parse_str($parts['query'] ?? '', $query);
        $ex = null;
        foreach ($this->exchanges as $i => $e) {
            if (!$e['used'] && $e['request']['method'] === $method && $e['request']['path'] === $path) {
                $this->exchanges[$i]['used'] = true;
                $ex = $e;
                break;
            }
        }
        if ($ex === null) {
            $this->ctx->fail("unexpected request $method $path?" . ($parts['query'] ?? ''));
            throw new TransportException(TransportException::NOT_SENT, 'no exchange');
        }
        $r = $ex['request'];
        $label = "$method $path";
        if (array_key_exists('query', $r)) {
            $this->ctx->match($r['query'], $query, "$label query", true);
        }
        foreach ($r['headers'] ?? [] as $k => $v) {
            $this->ctx->match($v, $headers[strtolower($k)] ?? null, "$label header $k");
        }
        foreach ($r['headersAbsent'] ?? [] as $h) {
            if (array_key_exists(strtolower($h), $headers)) {
                $this->ctx->fail("$label: header $h must be absent");
            }
        }
        if (array_key_exists('body', $r) || array_key_exists('bodyContains', $r)) {
            $decoded = $body === null ? null : json_decode($body, true);
            if ($body !== null && json_last_error() !== JSON_ERROR_NONE) {
                $this->ctx->fail("$label: body is not JSON");
            }
            if (array_key_exists('body', $r)) {
                $this->ctx->match($r['body'], $decoded, "$label body", true);
            }
            if (array_key_exists('bodyContains', $r)) {
                $this->ctx->match($r['bodyContains'], $decoded, "$label body");
            }
        }
        $resp = $ex['response'];
        $kind = $resp['network'] ?? null;
        if ($kind === 'timeout') {
            throw new TransportException(TransportException::TIMEOUT, 'mock timeout');
        }
        if ($kind === 'reset') {
            throw new TransportException(TransportException::RESET, 'mock reset');
        }
        if ($kind === 'not_sent') {
            throw new TransportException(TransportException::NOT_SENT, 'mock connection refused');
        }
        $text = array_key_exists('rawBody', $resp) ? $resp['rawBody'] : json_encode($resp['body'] ?? null, JSON_UNESCAPED_SLASHES | JSON_UNESCAPED_UNICODE | JSON_PRESERVE_ZERO_FRACTION);
        $h = [];
        foreach ($resp['headers'] ?? [] as $k => $v) {
            $h[strtolower($k)] = (string) $v;
        }

        return new TransportResponse((int) $resp['status'], $h, (string) $text);
    }

    public function assertAllUsed(string $where): void
    {
        foreach ($this->exchanges as $e) {
            if (!$e['used']) {
                $this->ctx->fail("$where: expected request {$e['request']['method']} {$e['request']['path']} was not made");
            }
        }
    }
}

/**
 * What the client holds: no fixture data, so dumping the client cannot reveal the mock's tokens.
 */
final class MockTransportProxy implements Transport
{
    /** @var array<int, MockServer> */
    private static array $servers = [];
    private static int $next = 0;

    private function __construct(private readonly int $id)
    {
    }

    public static function for(MockServer $server): self
    {
        self::$servers = [++self::$next => $server];

        return new self(self::$next);
    }

    public function send(string $method, string $url, #[\SensitiveParameter] array $headers, #[\SensitiveParameter] ?string $body, float $timeoutSeconds): TransportResponse
    {
        return self::$servers[$this->id]->send($method, $url, $headers, $body, $timeoutSeconds);
    }
}

final class FakeClock extends Clock
{
    /** @var list<float> */
    public array $sleeps = [];

    public function __construct(public float $t)
    {
    }

    public function now(): float
    {
        return $this->t;
    }

    public function sleep(float $seconds): void
    {
        $this->sleeps[] = $seconds;
        $this->t += $seconds;
    }

    public function random(): float
    {
        return 0.5;
    }
}

final class CaptureLogger extends AbstractLogger
{
    /** @var list<string> */
    public array $lines = [];

    public function log($level, string|\Stringable $message, array $context = []): void
    {
        $this->lines[] = $level . ' ' . $message . ' ' . json_encode($context);
    }
}
