<?php

declare(strict_types=1);

namespace PayPetal\Tests;

use PayPetal\Exception\AuthenticationException;
use PayPetal\Exception\SignatureVerificationException;
use PayPetal\Exception\ValidationException;
use PayPetal\Http\Transport;
use PayPetal\Http\TransportResponse;
use PayPetal\Internal\Json;
use PayPetal\Model\Payout;
use PayPetal\PayPetalClient;
use PayPetal\TokenStore\MemoryTokenStore;
use PayPetal\TokenStore\PsrSimpleCacheTokenStore;
use PayPetal\TokenStore\StoredToken;
use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;
use Psr\SimpleCache\CacheInterface;

final class UnitTest extends TestCase
{
    private const APP = 'app_test_unit';
    private const SECRET = 'sk_test_unit_secret_value';

    /** @param \Closure(string, string, ?string): TransportResponse $route */
    private static function transport(\Closure $route): Transport
    {
        return new class ($route) implements Transport {
            /** @var list<array{method: string, url: string, body: ?string}> */
            public array $calls = [];

            public function __construct(private \Closure $route)
            {
            }

            public function send(string $method, string $url, #[\SensitiveParameter] array $headers, #[\SensitiveParameter] ?string $body, float $timeoutSeconds): TransportResponse
            {
                $this->calls[] = ['method' => $method, 'url' => $url, 'body' => $body];

                return ($this->route)($method, (string) parse_url($url, PHP_URL_PATH), $body);
            }
        };
    }

    private static function ok(mixed $data): TransportResponse
    {
        return new TransportResponse(200, [], (string) json_encode(['status' => 'success', 'responseCode' => '00', 'responseData' => $data]));
    }

    private static function login(string $token = 'tok'): TransportResponse
    {
        return self::ok(['accessToken' => $token, 'expireAt' => '2099-01-01T00:00:00Z']);
    }

    /** @param array<string, mixed> $extra */
    private static function client(Transport $t, array $extra = []): PayPetalClient
    {
        return new PayPetalClient(['environment' => 'sandbox', 'appId' => self::APP, 'secretKey' => self::SECRET, 'transport' => $t] + $extra);
    }

    // ------------------------------------------------------------------ json and objects

    public function testExactDecimalsAndIntegerKeys(): void
    {
        $v = Json::decode('{"amount":12345678901234567.89,"fee":0.10,"totalPages":3,"sequence":2,"x":1E2,"neg":-0.5,"s":"7"}');
        self::assertIsArray($v);
        self::assertSame('12345678901234567.89', $v['amount']);
        self::assertSame('0.10', $v['fee']);
        self::assertSame(3, $v['totalPages']);
        self::assertSame(2, $v['sequence']);
        self::assertSame('100', $v['x']);
        self::assertSame('-0.5', $v['neg']);
        self::assertSame('7', $v['s']);
    }

    /** @return iterable<array{string}> */
    public static function badJson(): iterable
    {
        foreach (['NaN', '{"a":Infinity}', '{"a":-Infinity}', '{', '[1,]', '{"a":01}', '{"a":1.}', '{"a":.5}', '"unterminated'] as $b) {
            yield $b => [$b];
        }
    }

    #[DataProvider('badJson')]
    public function testInvalidJsonRejected(string $bad): void
    {
        $this->expectException(\JsonException::class);
        Json::decode($bad);
    }

    public function testObjectAccessAndUnknownFields(): void
    {
        $p = new Payout(['id' => 'po_1', 'totalDebit' => '15050', 'destination' => ['bankCode' => '000013'], 'brandNew' => 1]);
        self::assertSame('15050', $p->totalDebit);
        self::assertSame('15050', $p['totalDebit']);
        self::assertSame('000013', $p->destination->bankCode);
        self::assertSame(1, $p->brandNew);
        self::assertNull($p->failureCode);
        self::assertTrue($p->has('brandNew'));
        self::assertFalse($p->has('failureCode'));
        self::assertSame(['bankCode' => '000013'], $p->toArray()['destination']);
        self::assertSame(['bankCode' => '000013'], $p->raw()['destination']);
        self::assertSame('{"id":"po_1","totalDebit":"15050","destination":{"bankCode":"000013"},"brandNew":1}', json_encode($p));
        $this->expectException(\LogicException::class);
        $p->id = 'x'; // @phpstan-ignore-line read-only on purpose
    }

    // ------------------------------------------------------------------ config and secrets

    public function testTokenStoreKey(): void
    {
        $a = PayPetalClient::tokenStoreKey('sandbox', 'https://sandbox.paypetalhq.xyz', self::APP);
        self::assertStringStartsWith('paypetal:token:v1:sandbox:', $a);
        self::assertStringEndsWith(':' . self::APP, $a);
        self::assertNotSame($a, PayPetalClient::tokenStoreKey('production', 'https://connect.paypetal.co', self::APP));
    }

    public function testWebhooksUseTheWebhookSecretNeverTheSecretKey(): void
    {
        $body = '{"event":"payment.completed","reference":"r1"}';
        $sign = static fn (string $key): string => hash_hmac('sha256', $body, $key);
        $webhook = 'whsec_test_unit_value';
        $c = new PayPetalClient(['environment' => 'sandbox', 'appId' => self::APP, 'secretKey' => self::SECRET, 'webhookSecret' => $webhook]);
        self::assertSame('payment.completed', $c->webhooks->constructEvent($body, $sign($webhook))->type);
        self::assertFalse($c->webhooks->verifySignature($body, $sign(self::SECRET)));
        foreach (FixtureRunner::forms($c) as $form) {
            self::assertStringNotContainsString($webhook, $form);
        }
        $without = new PayPetalClient(['environment' => 'sandbox', 'appId' => self::APP, 'secretKey' => self::SECRET]);
        $this->expectException(SignatureVerificationException::class);
        $this->expectExceptionMessage('Pass your webhook secret');
        $without->webhooks->constructEvent($body, $sign(self::SECRET));
    }

    public function testEnvCredentialsAndNoSecretInAnyForm(): void
    {
        putenv('PAYPETAL_APP_ID=' . self::APP);
        putenv('PAYPETAL_SECRET_KEY=' . self::SECRET);
        putenv('PAYPETAL_ENVIRONMENT=sandbox');
        try {
            $c = new PayPetalClient();
            self::assertSame(self::APP, $c->appId);
            self::assertSame('sandbox', $c->environment);
            foreach (FixtureRunner::forms($c) as $form) {
                self::assertStringNotContainsString(self::SECRET, $form);
            }
            $t = new StoredToken('tok_secret_value', 1.0);
            ob_start();
            var_dump($t);
            debug_zval_dump($t);
            $dump = (string) ob_get_clean();
            self::assertStringNotContainsString('tok_secret_value', $dump . print_r($t, true) . var_export($t, true) . json_encode($t) . print_r((array) $t, true));
            $this->expectException(\LogicException::class);
            serialize($c);
        } finally {
            putenv('PAYPETAL_APP_ID');
            putenv('PAYPETAL_SECRET_KEY');
            putenv('PAYPETAL_ENVIRONMENT');
        }
    }

    /** @return iterable<string, array{array<string, mixed>}> */
    public static function badOptions(): iterable
    {
        yield 'no environment' => [[]];
        yield 'bad environment' => [['environment' => 'live']];
        yield 'zero timeout' => [['environment' => 'sandbox', 'timeout' => 0]];
        yield 'negative retries' => [['environment' => 'sandbox', 'maxRetries' => -1]];
        yield 'credentials in url' => [['environment' => 'sandbox', 'baseUrl' => 'https://u:p@example.com']];
        yield 'plain http' => [['environment' => 'sandbox', 'baseUrl' => 'http://example.com']];
        yield 'unknown option' => [['environment' => 'sandbox', 'secret_key' => 'x']];
    }

    /** @param array<string, mixed> $options */
    #[DataProvider('badOptions')]
    public function testInvalidOptions(array $options): void
    {
        $this->expectException(ValidationException::class);
        new PayPetalClient($options); // @phpstan-ignore-line deliberately invalid
    }

    public function testLocalhostHttpAllowed(): void
    {
        self::assertSame('http://127.0.0.1:1234', (new PayPetalClient(['environment' => 'sandbox', 'baseUrl' => 'http://127.0.0.1:1234/']))->baseUrl);
    }

    public function testFloatAndIntAmountsRejectedWithoutNetwork(): void
    {
        $t = self::transport(static fn (): TransportResponse => self::ok([]));
        $c = self::client($t);
        foreach ([2500.5, 2500, '2500.555', '-1', '0.00', '1e3'] as $bad) {
            try {
                $c->payouts->create(['sourceId' => 'pw-1', 'amount' => $bad, 'bankCode' => '000013', 'accountNumber' => '0123456789']); // @phpstan-ignore-line
                self::fail('accepted ' . var_export($bad, true));
            } catch (ValidationException $e) {
                self::assertSame('amount', $e->getParam());
                self::assertMatchesRegularExpression('/^pp_sdk_[0-9a-f]{32}$/', (string) $e->getReference());
            }
        }
        self::assertSame([], $t->calls); // @phpstan-ignore-line anonymous class property
    }

    public function testInvalidUtf8IsAValidationError(): void
    {
        $t = self::transport(static fn (string $m, string $path): TransportResponse => $path === '/api/auth/login' ? self::login() : self::ok([]));
        try {
            self::client($t)->customers->create(['fullname' => "Ada \xB1", 'email' => 'a@example.com', 'phoneNumber' => '+2348000000001']);
            self::fail('expected a validation error');
        } catch (ValidationException $e) {
            self::assertSame('invalid_encoding', $e->getErrorCode());
        }
        self::assertCount(0, $t->calls, 'nothing is sent, not even the login'); // @phpstan-ignore-line
    }

    public function testUnknownParameterRejected(): void
    {
        $c = self::client(self::transport(static fn (): TransportResponse => self::ok([])));
        $this->expectException(ValidationException::class);
        $this->expectExceptionMessage('Unknown parameter "redirect_url"');
        $c->payments->create(['amount' => '10.00', 'description' => 'x', 'redirect_url' => 'https://x.example']); // @phpstan-ignore-line
    }

    public function testBcMathNumberAccepted(): void
    {
        if (!class_exists('BcMath\Number')) {
            self::markTestSkipped('BcMath\Number needs PHP 8.4+ with bcmath');
        }
        $bodies = [];
        $t = self::transport(static function (string $m, string $path, ?string $body) use (&$bodies): TransportResponse {
            if ($path === '/api/auth/login') {
                return self::login();
            }
            $bodies[] = json_decode((string) $body, true);

            return self::ok(['id' => 'po_1']);
        });
        $number = new \BcMath\Number('1500.50');
        self::client($t)->payouts->create(['sourceId' => 'pw-1', 'amount' => $number, 'bankCode' => '000013', 'accountNumber' => '0123456789']); // @phpstan-ignore-line
        self::assertSame('1500.50', $bodies[0]['amount']);
    }

    // ------------------------------------------------------------------ auth

    public function testSharedPsr16StoreMeansOneLogin(): void
    {
        $logins = 0;
        $route = static function (string $m, string $path) use (&$logins): TransportResponse {
            if ($path === '/api/auth/login') {
                $logins++;

                return self::login('tok_shared');
            }

            return self::ok([]);
        };
        $cache = new ArrayCache();
        // Two "requests" (two clients, as under PHP-FPM) sharing one cache.
        self::client(self::transport($route), ['tokenStore' => new PsrSimpleCacheTokenStore($cache)])->banks->list();
        self::client(self::transport($route), ['tokenStore' => new PsrSimpleCacheTokenStore($cache)])->banks->list();
        self::assertSame(1, $logins);
        self::assertCount(1, $cache->data);
        foreach (array_keys($cache->data) as $key) {
            self::assertStringNotContainsString(self::SECRET, $key);
            self::assertDoesNotMatchRegularExpression('#[{}()/\\\\@:]#', $key, 'PSR-16 reserved characters');
        }
    }

    public function testRejectedTokenIsReplacedInSharedStore(): void
    {
        $logins = 0;
        $t = self::transport(static function (string $m, string $path) use (&$logins): TransportResponse {
            if ($path === '/api/auth/login') {
                $logins++;

                return self::login('tok_fresh');
            }

            return $logins === 0 // the cached token is still in use: the API rejects it
                ? new TransportResponse(401, [], '{"status":"error","responseData":{"type":"authentication_error","code":"token_expired"}}')
                : self::ok([]);
        });
        $store = new MemoryTokenStore();
        $key = PayPetalClient::tokenStoreKey('sandbox', 'https://sandbox.paypetalhq.xyz', self::APP);
        $store->set($key, new StoredToken('tok_revoked', 4_000_000_000.0), 60);

        self::client($t, ['tokenStore' => $store])->banks->list();

        self::assertSame(1, $logins);
        self::assertSame('tok_fresh', $store->get($key)?->accessToken());
    }

    public function testFailedLoginIsNotCached(): void
    {
        $logins = 0;
        $t = self::transport(static function (string $m, string $path) use (&$logins): TransportResponse {
            if ($path === '/api/auth/login') {
                $logins++;

                return $logins === 1
                    ? new TransportResponse(400, [], '{"status":"error","responseData":{"type":"validation_error","code":"invalid_credentials","message":"Invalid Credentials"}}')
                    : self::login();
            }

            return self::ok([]);
        });
        $c = self::client($t);
        try {
            $c->banks->list();
            self::fail('expected an authentication error');
        } catch (AuthenticationException) {
        }
        $c->banks->list();
        self::assertSame(2, $logins);
    }

    public function testWithResponseAndLastResponse(): void
    {
        $t = self::transport(static fn (string $m, string $path): TransportResponse => $path === '/api/auth/login'
            ? self::login()
            : new TransportResponse(200, ['x-ratelimit-remaining' => '59'], '{"status":"success","responseCode":"00","message":"ok","responseData":{"customerId":"cust_1"}}'));
        $c = self::client($t);
        $res = $c->customers->withResponse()->retrieve('cust_1');
        self::assertSame('cust_1', $res->data->customerId);
        self::assertSame('59', $res->headers['x-ratelimit-remaining']);
        self::assertSame('00', $res->responseCode);
        self::assertSame('ok', $c->lastResponse()?->message);
        $this->expectException(\BadMethodCallException::class);
        $c->customers->withResponse()->nope(); // @phpstan-ignore-line
    }
}

/** Minimal PSR-16 cache for tests. */
final class ArrayCache implements CacheInterface
{
    /** @var array<string, mixed> */
    public array $data = [];

    public function get(string $key, mixed $default = null): mixed
    {
        return $this->data[$key] ?? $default;
    }

    public function set(string $key, mixed $value, null|int|\DateInterval $ttl = null): bool
    {
        $this->data[$key] = $value;

        return true;
    }

    public function delete(string $key): bool
    {
        unset($this->data[$key]);

        return true;
    }

    public function clear(): bool
    {
        $this->data = [];

        return true;
    }

    /** @return iterable<string, mixed> */
    public function getMultiple(iterable $keys, mixed $default = null): iterable
    {
        $out = [];
        foreach ($keys as $k) {
            $out[$k] = $this->get($k, $default);
        }

        return $out;
    }

    /** @param iterable<string, mixed> $values */
    public function setMultiple(iterable $values, null|int|\DateInterval $ttl = null): bool
    {
        foreach ($values as $k => $v) {
            $this->set($k, $v);
        }

        return true;
    }

    public function deleteMultiple(iterable $keys): bool
    {
        foreach ($keys as $k) {
            $this->delete($k);
        }

        return true;
    }

    public function has(string $key): bool
    {
        return isset($this->data[$key]);
    }
}
