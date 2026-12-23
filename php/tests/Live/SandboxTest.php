<?php

declare(strict_types=1);

namespace PayPetal\Tests\Live;

use PayPetal\Exception\NotFoundException;
use PayPetal\PayPetalClient;
use PHPUnit\Framework\TestCase;

/**
 * Optional live tests against the SANDBOX only. Skipped unless PAYPETAL_SANDBOX_APP_ID and
 * PAYPETAL_SANDBOX_SECRET_KEY are set. They never touch production: each test aborts unless the client points
 * at the sandbox host.
 */
final class SandboxTest extends TestCase
{
    private static function client(): PayPetalClient
    {
        $appId = getenv('PAYPETAL_SANDBOX_APP_ID');
        $secret = getenv('PAYPETAL_SANDBOX_SECRET_KEY');
        if (!is_string($appId) || $appId === '' || !is_string($secret) || $secret === '') {
            self::markTestSkipped('set PAYPETAL_SANDBOX_APP_ID and PAYPETAL_SANDBOX_SECRET_KEY to run live sandbox tests');
        }
        $c = new PayPetalClient(['environment' => 'sandbox', 'appId' => $appId, 'secretKey' => $secret]);
        self::assertSame('https://sandbox.paypetalhq.xyz', $c->baseUrl, 'live tests must only run against the sandbox');

        return $c;
    }

    public function testReadOnlyCalls(): void
    {
        $c = self::client();
        self::assertNotEmpty($c->banks->list());
        self::assertIsArray($c->customers->list(['size' => 1])->data);
        self::assertIsString($c->payouts->getWallet()->balance, 'money is an exact decimal string');
    }

    public function testPaymentLinkIsIdempotentOnReference(): void
    {
        $c = self::client();
        $reference = 'sdk-live-' . time() . '-' . bin2hex(random_bytes(3));
        $params = ['amount' => '100.00', 'description' => 'SDK live test', 'redirectUrl' => 'https://example.com/return', 'reference' => $reference];
        $a = $c->payments->create($params);
        $b = $c->payments->create($params);
        self::assertSame($a->data->transactionId, $b->data->transactionId, 'same reference returns the same transaction');
        self::assertSame($reference, $c->transactions->retrieve($reference)->reference);
    }

    public function testUnknownResourceThrowsNotFound(): void
    {
        $c = self::client();
        $this->expectException(NotFoundException::class);
        $c->payouts->retrieve('po_does_not_exist_sdk_test');
    }
}
