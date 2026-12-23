<?php

declare(strict_types=1);

namespace PayPetal\Tests;

use GuzzleHttp\Client as Guzzle;
use PayPetal\Exception\ConnectionException;
use PayPetal\Exception\PayPetalException;
use PayPetal\PayPetalClient;
use PHPUnit\Framework\TestCase;

/** Real HTTP against PHP's built-in server, through the cURL transport and through Guzzle (PSR-18). */
final class HttpTest extends TestCase
{
    private static mixed $proc = null;
    private static string $base = '';
    private static string $log = '';

    public static function setUpBeforeClass(): void
    {
        $port = self::freePort();
        self::$log = tempnam(sys_get_temp_dir(), 'pp-log-') ?: '/tmp/pp-test-requests.log';
        $cmd = [PHP_BINARY, '-S', "127.0.0.1:$port", __DIR__ . '/server/router.php'];
        self::$proc = proc_open($cmd, [1 => ['file', '/dev/null', 'w'], 2 => ['file', '/dev/null', 'w']], $pipes, null, ['PP_TEST_LOG' => self::$log]);
        self::$base = "http://127.0.0.1:$port";
        for ($i = 0; $i < 100; $i++) {
            $s = @fsockopen('127.0.0.1', $port);
            if ($s !== false) {
                fclose($s);

                return;
            }
            usleep(50_000);
        }
        self::fail('test server did not start');
    }

    public static function tearDownAfterClass(): void
    {
        if (is_resource(self::$proc)) {
            proc_terminate(self::$proc);
            proc_close(self::$proc);
        }
        @unlink(self::$log);
    }

    protected function setUp(): void
    {
        file_put_contents(self::$log, '');
    }

    private static function freePort(): int
    {
        $s = stream_socket_server('tcp://127.0.0.1:0');
        self::assertNotFalse($s);
        $name = (string) stream_socket_get_name($s, false);
        fclose($s);

        return (int) substr($name, strrpos($name, ':') + 1);
    }

    /** @return list<array{method: string, path: string, auth: ?string, body: string}> */
    private static function requests(): array
    {
        $lines = array_filter(explode("\n", (string) file_get_contents(self::$log)));

        return array_values(array_map(static fn (string $l): array => json_decode($l, true), $lines));
    }

    /** @param array<string, mixed> $extra */
    private static function client(array $extra = []): PayPetalClient
    {
        return new PayPetalClient(['environment' => 'sandbox', 'appId' => 'app_test_unit', 'secretKey' => 'sk_test_unit_secret_value', 'baseUrl' => self::$base] + $extra);
    }

    public function testCurlLoginMoneyAndHeaders(): void
    {
        $c = self::client();
        $res = $c->payouts->withResponse()->getWallet();
        self::assertSame('99999999999999999.99', $res->data->balance);
        self::assertSame(200, $res->status);
        self::assertSame('req_1', $res->headers['x-request-id']);
        [$login, $call] = self::requests();
        self::assertNull($login['auth']);
        self::assertSame(PayPetalClient::loginPayload('app_test_unit', 'sk_test_unit_secret_value'), json_decode($login['body'], true));
        self::assertSame('Bearer tok_http', $call['auth']);
        self::assertSame('req_1', $c->lastResponse()?->headers['x-request-id']);
    }

    public function testCurlTimeoutIsOutcomeUnknown(): void
    {
        $c = self::client(['timeout' => 0.3]);
        $c->payouts->getWallet();
        try {
            $c->payouts->authorize('po_slow', '123456');
            self::fail('expected a timeout');
        } catch (ConnectionException $e) {
            self::assertTrue($e->isOutcomeUnknown());
            self::assertSame('timeout', $e->getErrorCode());
            self::assertStringNotContainsString('123456', $e->getTraceAsString() . var_export($e, true) . print_r($e, true));
        }
        self::assertCount(1, array_filter(self::requests(), static fn (array $r): bool => str_ends_with($r['path'], '/authorize')), 'authorize must not be retried');
    }

    public function testCurlRedirectIsNotFollowed(): void
    {
        try {
            self::client()->payouts->retrieve('po_redirect');
            self::fail('expected an error');
        } catch (PayPetalException $e) {
            self::assertSame(302, $e->getHttpStatus());
        }
        self::assertSame(['/api/auth/login', '/api/v1/payouts/po_redirect'], array_column(self::requests(), 'path'));
    }

    public function testConnectionRefusedIsNotSentAndRetried(): void
    {
        $port = self::freePort();
        $clock = new FakeClock(0.0);
        $c = new PayPetalClient(['environment' => 'sandbox', 'appId' => 'a', 'secretKey' => 'sk_test_unit_secret_value', 'baseUrl' => "http://127.0.0.1:$port", 'clock' => $clock]);
        try {
            $c->payouts->authorize('po_1', '123456');
            self::fail('expected a connection error');
        } catch (ConnectionException $e) {
            self::assertFalse($e->isOutcomeUnknown());
            self::assertSame('connection_failed', $e->getErrorCode());
        }
        self::assertCount(2, $clock->sleeps);
    }

    public function testGuzzlePsr18(): void
    {
        $c = self::client(['httpClient' => new Guzzle(['timeout' => 0.3])]);
        self::assertSame('99999999999999999.99', $c->payouts->getWallet()->balance);
        try {
            $c->payouts->authorize('po_slow', '123456');
            self::fail('expected a timeout');
        } catch (ConnectionException $e) {
            self::assertTrue($e->isOutcomeUnknown());
            self::assertSame('timeout', $e->getErrorCode());
            self::assertNull($e->getPrevious(), 'must not chain the PSR-18 exception (it carries the request headers)');
            self::assertStringNotContainsString('tok_http', var_export($e, true));
        }
    }

    public function testGuzzleConnectionRefusedIsNotSent(): void
    {
        $port = self::freePort();
        $clock = new FakeClock(0.0);
        $c = new PayPetalClient(['environment' => 'sandbox', 'appId' => 'a', 'secretKey' => 'sk_test_unit_secret_value', 'baseUrl' => "http://127.0.0.1:$port", 'clock' => $clock, 'httpClient' => new Guzzle()]);
        try {
            $c->payouts->authorize('po_1', '123456');
            self::fail('expected a connection error');
        } catch (ConnectionException $e) {
            self::assertFalse($e->isOutcomeUnknown());
        }
        self::assertCount(2, $clock->sleeps);
    }
}
