<?php

declare(strict_types=1);

namespace PayPetal\Tests;

use Illuminate\Container\Container;
use Illuminate\Contracts\Cache\Repository as Cache;
use Illuminate\Http\Request;
use PayPetal\Examples\Laravel\PayPetalServiceProvider;
use PayPetal\Examples\Laravel\PayPetalWebhookController;
use PayPetal\Examples\Webhook\DedupeStore;
use PayPetal\Http\Transport;
use PayPetal\Http\TransportResponse;
use PayPetal\PayPetalClient;
use PHPUnit\Framework\TestCase;

use function PayPetal\Examples\Payout\main as payoutMain;
use function PayPetal\Examples\Quickstart\main as quickstartMain;
use function PayPetal\Examples\TrustVault\main as trustVaultMain;
use function PayPetal\Examples\Webhook\handle as webhookHandle;

require_once __DIR__ . '/../examples/quickstart.php';
require_once __DIR__ . '/../examples/payout.php';
require_once __DIR__ . '/../examples/trustvault.php';
require_once __DIR__ . '/../examples/webhook.php';

/** Runs every example end-to-end against a mocked sandbox (no network). */
final class ExamplesTest extends TestCase
{
    private const SECRET = 'sk_test_example_secret';
    private const WEBHOOK_SECRET = 'whsec_test_example_secret';

    /** @var list<array{method: string, path: string, body: mixed}> */
    private array $calls = [];

    /** @param \Closure(string, string, mixed): TransportResponse $route */
    private function client(\Closure $route): PayPetalClient
    {
        $calls = &$this->calls;
        $t = new class ($route, $calls) implements Transport {
            /** @param list<array{method: string, path: string, body: mixed}> $calls */
            public function __construct(private \Closure $route, private array &$calls)
            {
            }

            public function send(string $method, string $url, #[\SensitiveParameter] array $headers, #[\SensitiveParameter] ?string $body, float $timeoutSeconds): TransportResponse
            {
                TestCase::assertStringStartsWith('https://sandbox.paypetalhq.xyz/', $url, 'examples must only call the sandbox');
                $path = (string) parse_url($url, PHP_URL_PATH);
                $decoded = $body === null ? null : json_decode($body, true);
                $this->calls[] = ['method' => $method, 'path' => $path, 'body' => $decoded];
                if ($path === '/api/auth/login') {
                    return ExamplesTest::ok(['accessToken' => 'tok_example', 'expireAt' => '2099-01-01T00:00:00Z']);
                }

                return ($this->route)($method, $path, $decoded);
            }
        };

        return new PayPetalClient(['environment' => 'sandbox', 'appId' => 'app_test_example', 'secretKey' => self::SECRET, 'webhookSecret' => self::WEBHOOK_SECRET, 'transport' => $t]);
    }

    public static function ok(mixed $data): TransportResponse
    {
        return new TransportResponse(200, [], (string) json_encode(['status' => 'success', 'responseCode' => '00', 'message' => 'ok', 'responseData' => $data]));
    }

    public function testQuickstart(): void
    {
        $c = $this->client(static fn (string $m, string $path, mixed $body): TransportResponse => $path === '/api/v1/pay/initiate'
            ? self::ok(['paymentUrl' => 'https://sandbox.paypetalhq.xyz/pay?pid=x', 'data' => ['amount' => 2500]])
            : self::ok(['transactionId' => 'T1', 'reference' => 'x', 'status' => 'PENDING', 'amount' => 2500]));
        $this->expectOutputRegex('/Transaction status: PENDING/');
        quickstartMain($c);
        self::assertSame(['/api/auth/login', '/api/v1/pay/initiate'], array_column(array_slice($this->calls, 0, 2), 'path'));
        self::assertSame('2500.00', $this->calls[1]['body']['amount']);
        self::assertSame('/api/v1/transaction/' . $this->calls[1]['body']['reference'], $this->calls[2]['path']);
    }

    /** @return \Closure(string, string, mixed): TransportResponse */
    private static function payoutRoute(bool $authorizeFails): \Closure
    {
        return static function (string $m, string $path, mixed $body) use ($authorizeFails): TransportResponse {
            return match (true) {
                $path === '/api/v1/account/payout-wallet' => self::ok(['id' => 'pw-1', 'balance' => 50000, 'currency' => 'NGN']),
                $path === '/api/v1/account/bank/validate' => self::ok(['accountName' => 'ADA', 'accountNumber' => '0123456789', 'bankCode' => '000013', 'bankName' => 'Test Bank']),
                $path === '/api/v1/payouts' => self::ok(['id' => 'po_1', 'reference' => is_array($body) ? $body['reference'] : '', 'status' => 'AWAITING_AUTHORIZATION']),
                $authorizeFails && str_ends_with($path, '/authorize') => new TransportResponse(502, [], 'bad gateway'),
                default => self::ok(['id' => 'po_1', 'status' => 'PROCESSING']),
            };
        };
    }

    public function testPayout(): void
    {
        $this->expectOutputRegex('/Payout is now PROCESSING/');
        payoutMain($this->client(self::payoutRoute(false)), '123456');
        $create = array_values(array_filter($this->calls, static fn (array $c): bool => $c['path'] === '/api/v1/payouts'))[0];
        self::assertSame('pw-1', $create['body']['sourceId']);
        self::assertSame('15000.00', $create['body']['amount']);
        self::assertStringStartsWith('vendor-payout-', $create['body']['reference']);
        $auth = array_values(array_filter($this->calls, static fn (array $c): bool => $c['path'] === '/api/v1/payouts/po_1/authorize'))[0];
        self::assertSame(['code' => '123456'], $auth['body']);
    }

    public function testPayoutOutcomeUnknownChecksState(): void
    {
        $this->expectOutputRegex('/outcome was unknown; payout is PROCESSING/');
        payoutMain($this->client(self::payoutRoute(true)), '123456');
        self::assertCount(1, array_filter($this->calls, static fn (array $c): bool => str_ends_with($c['path'], '/authorize')), 'authorize must never be retried');
        self::assertSame(['method' => 'GET', 'path' => '/api/v1/payouts/po_1', 'body' => null], end($this->calls));
    }

    public function testTrustVault(): void
    {
        $c = $this->client(static fn (string $m, string $path): TransportResponse => match (true) {
            $path === '/api/v1/customer' => self::ok(['customerId' => 'cust_0000000000ex01', 'fullname' => 'Ada Example']),
            $path === '/api/v1/escrow/trustvault/agreement' => self::ok(['paymentInfo' => ['paymentUrl' => 'https://sandbox.paypetalhq.xyz/pay'], 'agreement' => ['reference' => 'TV-1']]),
            str_ends_with($path, '/release/auth') => self::ok(['message' => 'sent']),
            default => self::ok(['reference' => 'TV-1', 'status' => 'RELEASED', 'amount' => 20000, 'releasedNow' => 20000, 'remainingAmount' => 0]),
        });
        $this->expectOutputRegex('/Released 20000, remaining 0/');
        trustVaultMain($c, '654321');
        $create = $this->calls[2];
        self::assertSame('cust_0000000000ex01', $create['body']['customerId']);
        self::assertMatchesRegularExpression('/^pp_sdk_[0-9a-f]{32}$/', $create['body']['referenceId']);
        $release = end($this->calls);
        self::assertSame('PUT', $release['method']);
        self::assertStringEndsWith('/TV-1/release', $release['path']);
        self::assertSame(['code' => '654321'], $release['body']);
    }

    private const BODY = '{"event":"payment.completed","reference":"ref_wh_1","amount":2500.50,"timestamp":"2027-01-04T10:00:00Z"}';

    private static function sign(string $body, string $secret = self::WEBHOOK_SECRET): string
    {
        return hash_hmac('sha256', $body, $secret);
    }

    public function testPlainPhpWebhook(): void
    {
        $c = $this->client(static fn (): TransportResponse => self::ok([]));
        $seen = new DedupeStore();
        $this->expectOutputString("paid ref_wh_1 2500.50\n"); // exact amount, printed once
        self::assertSame([200, 'ok'], webhookHandle($c, self::BODY, self::sign(self::BODY), $seen));
        self::assertSame([200, 'duplicate'], webhookHandle($c, self::BODY, self::sign(self::BODY), $seen));
        self::assertSame([400, 'invalid signature'], webhookHandle($c, self::BODY, self::sign(self::BODY, 'wrong'), $seen));
        self::assertSame([400, 'invalid signature'], webhookHandle($c, self::BODY . ' ', self::sign(self::BODY), $seen));
        self::assertSame([400, 'invalid signature'], webhookHandle($c, self::BODY, null, $seen));
    }

    public function testLaravelWebhookController(): void
    {
        $controller = new PayPetalWebhookController($this->client(static fn (): TransportResponse => self::ok([])));
        $good = Request::create('/webhooks/paypetal', 'POST', [], [], [], ['HTTP_X_PAYPETAL_SIGNATURE' => self::sign(self::BODY), 'CONTENT_TYPE' => 'application/json'], self::BODY);
        self::assertSame(200, $controller($good)->getStatusCode());
        $bad = Request::create('/webhooks/paypetal', 'POST', [], [], [], ['HTTP_X_PAYPETAL_SIGNATURE' => str_repeat('0', 64)], self::BODY);
        self::assertSame(400, $controller($bad)->getStatusCode());
        $missing = Request::create('/webhooks/paypetal', 'POST', [], [], [], [], self::BODY);
        self::assertSame(400, $controller($missing)->getStatusCode());
    }

    public function testLaravelServiceProviderUsesTheCacheAsTokenStore(): void
    {
        putenv('PAYPETAL_ENVIRONMENT=sandbox');
        try {
            $app = new Container();
            $cache = $this->createMock(Cache::class);
            $app->instance(Cache::class, $cache);
            (new PayPetalServiceProvider($app))->register(); // @phpstan-ignore-line a plain container stands in for the application
            $client = $app->make(PayPetalClient::class);
            self::assertInstanceOf(PayPetalClient::class, $client);
            self::assertSame($client, $app->make(PayPetalClient::class), 'one client per process');
        } finally {
            putenv('PAYPETAL_ENVIRONMENT');
        }
    }
}
