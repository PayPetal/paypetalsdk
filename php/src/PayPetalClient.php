<?php

declare(strict_types=1);

namespace PayPetal;

use PayPetal\Exception\AuthenticationException;
use PayPetal\Exception\ValidationException;
use PayPetal\Http\CurlTransport;
use PayPetal\Http\Psr18Transport;
use PayPetal\Http\Transport;
use PayPetal\Internal\Clock;
use PayPetal\Internal\Requester;
use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Secret;
use PayPetal\Internal\TokenManager;
use PayPetal\Resource\Banks;
use PayPetal\Resource\Collections;
use PayPetal\Resource\Customers;
use PayPetal\Resource\Payments;
use PayPetal\Resource\PayoutAccounts;
use PayPetal\Resource\Payouts;
use PayPetal\Resource\SubWallets;
use PayPetal\Resource\Transactions;
use PayPetal\Resource\TrustCore;
use PayPetal\Resource\TrustVault;
use PayPetal\TokenStore\MemoryTokenStore;
use PayPetal\TokenStore\TokenStore;
use PayPetal\Webhook\Webhooks;
use Psr\Http\Client\ClientInterface;
use Psr\Http\Message\RequestFactoryInterface;
use Psr\Http\Message\StreamFactoryInterface;
use Psr\Log\LoggerInterface;

/**
 * The PayPetal API client. **Server-side only**: it holds your secret key.
 *
 * Create one per app ID and reuse it; it caches the access token. Under PHP-FPM, pass a shared `tokenStore`
 * (see {@see \PayPetal\TokenStore\PsrSimpleCacheTokenStore}) so each request doesn't log in again.
 *
 * Options:
 * - `environment` (required): `sandbox` or `production`, or the PAYPETAL_ENVIRONMENT variable. There is no
 *   default, so you never move real money by accident.
 * - `appId`, `secretKey`: default to PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY.
 * - `webhookSecret`: checks webhook signatures; not your secret key. Defaults to PAYPETAL_WEBHOOK_SECRET.
 * - `baseUrl`: override the API host (tests, mocks); https only, except localhost.
 * - `timeout`: seconds per attempt (default 30; built-in transport only).
 * - `maxRetries`: automatic retries for safe failures (default 2; 0 disables).
 * - `maxRetryAfter`: longest Retry-After (seconds) to wait on a 429 before throwing (default 60).
 * - `httpClient`: any PSR-18 client; with `requestFactory` and `streamFactory` (PSR-17), detected for Guzzle
 *   and Symfony when omitted.
 * - `curlOptions`: extra CURLOPT_* options for the built-in transport, such as a proxy.
 * - `tokenStore`: a {@see TokenStore} (default: in memory, this process only).
 * - `logger`: a PSR-3 logger; receives debug events (method, path, status, attempt, delay). Never credentials.
 * - `userAgentSuffix`: appended to the User-Agent header.
 */
final class PayPetalClient
{
    public const BASE_URLS = [
        'sandbox' => 'https://sandbox.paypetalhq.xyz',
        'production' => 'https://connect.paypetal.co',
    ];

    private const OPTIONS = ['environment', 'appId', 'secretKey', 'webhookSecret', 'baseUrl', 'timeout', 'maxRetries', 'maxRetryAfter',
        'httpClient', 'requestFactory', 'streamFactory', 'transport', 'curlOptions', 'tokenStore', 'logger',
        'userAgentSuffix', 'clock'];
    private const LOCAL_HOSTS = ['localhost', '127.0.0.1', '::1', '[::1]'];

    public readonly Customers $customers;
    public readonly Payments $payments;
    public readonly Collections $collections;
    public readonly Transactions $transactions;
    public readonly Banks $banks;
    public readonly SubWallets $subWallets;
    public readonly Payouts $payouts;
    public readonly PayoutAccounts $payoutAccounts;
    public readonly TrustCore $trustCore;
    public readonly TrustVault $trustVault;
    public readonly Webhooks $webhooks;

    public readonly string $environment;
    public readonly string $baseUrl;
    public readonly ?string $appId;

    private ?Secret $secretKey;
    private ?Secret $webhookSecret;
    private Requester $requester;

    /**
     * @param array{environment?: 'sandbox'|'production', appId?: string, secretKey?: string, webhookSecret?: string, baseUrl?: string, timeout?: int|float, maxRetries?: int, maxRetryAfter?: int|float, httpClient?: ClientInterface, requestFactory?: RequestFactoryInterface, streamFactory?: StreamFactoryInterface, transport?: Transport, curlOptions?: array<int, mixed>, tokenStore?: TokenStore, logger?: LoggerInterface, userAgentSuffix?: string} $options
     *
     * @throws ValidationException on invalid configuration
     */
    public function __construct(#[\SensitiveParameter] array $options = [])
    {
        foreach (array_keys($options) as $k) {
            if (!in_array($k, self::OPTIONS, true)) {
                throw self::configError(sprintf('Unknown option "%s".', $k), (string) $k);
            }
        }
        $env = $options['environment'] ?? self::env('PAYPETAL_ENVIRONMENT');
        if (!is_string($env) || !isset(self::BASE_URLS[$env])) {
            throw self::configError("environment is required: pass 'environment' => 'sandbox' or 'production' (or set PAYPETAL_ENVIRONMENT).", 'environment');
        }
        $this->environment = $env;
        $this->baseUrl = self::checkBaseUrl($options['baseUrl'] ?? self::BASE_URLS[$env]);
        $appId = $options['appId'] ?? self::env('PAYPETAL_APP_ID');
        $this->appId = is_string($appId) ? $appId : null;
        $secret = $options['secretKey'] ?? self::env('PAYPETAL_SECRET_KEY');
        $this->secretKey = is_string($secret) && $secret !== '' ? new Secret($secret) : null;
        $webhookSecret = $options['webhookSecret'] ?? self::env('PAYPETAL_WEBHOOK_SECRET');
        $this->webhookSecret = is_string($webhookSecret) && $webhookSecret !== '' ? new Secret($webhookSecret) : null;

        $timeout = $options['timeout'] ?? 30;
        if (!is_int($timeout) && !is_float($timeout) || $timeout <= 0) {
            throw self::configError('timeout must be a positive number of seconds.', 'timeout');
        }
        $maxRetries = $options['maxRetries'] ?? 2;
        if (!is_int($maxRetries) || $maxRetries < 0 || $maxRetries > 10) {
            throw self::configError('maxRetries must be an integer from 0 to 10.', 'maxRetries');
        }
        $maxRetryAfter = $options['maxRetryAfter'] ?? 60;
        if (!is_int($maxRetryAfter) && !is_float($maxRetryAfter) || $maxRetryAfter < 0) {
            throw self::configError('maxRetryAfter must be a number of seconds.', 'maxRetryAfter');
        }
        $clock = $options['clock'] ?? new Clock();
        if (!$clock instanceof Clock) {
            throw self::configError('clock must be a Clock.', 'clock');
        }
        $logger = $options['logger'] ?? null;
        if ($logger !== null && !$logger instanceof LoggerInterface) {
            throw self::configError('logger must be a PSR-3 LoggerInterface.', 'logger');
        }
        $store = $options['tokenStore'] ?? null;
        if ($store !== null && !$store instanceof TokenStore) {
            throw self::configError('tokenStore must implement PayPetal\TokenStore\TokenStore.', 'tokenStore');
        }
        if ($store === null && $logger !== null && in_array(PHP_SAPI, ['fpm-fcgi', 'cgi-fcgi', 'apache2handler'], true)) {
            $logger->warning('paypetal: no tokenStore configured under ' . PHP_SAPI . ', so every request logs in again. Use PayPetal\TokenStore\PsrSimpleCacheTokenStore.');
        }
        $suffix = $options['userAgentSuffix'] ?? null;
        $userAgent = 'paypetal-php/' . Version::VERSION . ' php/' . PHP_VERSION . (is_string($suffix) && $suffix !== '' ? ' ' . $suffix : '');

        $transport = self::transport($options);
        $secrets = fn (): array => $this->secrets();
        $make = fn (): Requester => new Requester($transport, $this->baseUrl, (float) $timeout, $maxRetries, (float) $maxRetryAfter, $userAgent, $clock, $secrets, $logger);

        $loginRequester = $make();
        $this->requester = $make();
        $this->requester->tokens = new TokenManager(
            $store ?? new MemoryTokenStore(),
            self::tokenStoreKey($this->environment, $this->baseUrl, $this->appId ?? ''),
            $clock,
            fn (): array => $this->login($loginRequester),
        );

        $r = $this->requester;
        $this->customers = new Customers($r);
        $this->payments = new Payments($r);
        $this->collections = new Collections($r);
        $this->transactions = new Transactions($r);
        $this->banks = new Banks($r);
        $this->subWallets = new SubWallets($r);
        $this->payouts = new Payouts($r);
        $this->payoutAccounts = new PayoutAccounts($r);
        $this->trustCore = new TrustCore($r);
        $this->trustVault = new TrustVault($r);
        $this->webhooks = new Webhooks(fn (): ?string => $this->webhookSecret?->reveal());
    }

    /**
     * Status, headers, `responseCode` and `message` of the last successful API call made by this client.
     *
     * @return ApiResponse<mixed>|null
     */
    public function lastResponse(): ?ApiResponse
    {
        return $this->requester->lastResponse();
    }

    /** `paypetal:token:v1:{environment}:{hash12(baseUrl)}:{appId}`. Never contains the secret key. */
    public static function tokenStoreKey(string $environment, string $baseUrl, string $appId): string
    {
        return sprintf('paypetal:token:v1:%s:%s:%s', $environment, substr(hash('sha256', $baseUrl), 0, 12), $appId);
    }

    /** @return array{base64Hashed: string} `base64("secretKey:appId")` */
    public static function loginPayload(string $appId, #[\SensitiveParameter] string $secretKey): array
    {
        return ['base64Hashed' => base64_encode($secretKey . ':' . $appId)];
    }

    /** @return array{0: string, 1: mixed} */
    private function login(Requester $requester): array
    {
        if ($this->appId === null || $this->appId === '' || $this->secretKey === null) {
            throw new AuthenticationException(
                'Missing credentials: pass appId and secretKey, or set PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY.',
                errorCode: 'missing_credentials',
            );
        }
        $res = $requester->request(new RequestSpec('POST', Requester::LOGIN_PATH, 'read', body: self::loginPayload($this->appId, $this->secretKey->reveal()), noAuth: true));
        $data = is_array($res->data) ? $res->data : [];
        $token = $data['accessToken'] ?? null;
        if (!is_string($token) || $token === '') {
            throw new AuthenticationException('Login succeeded but no access token was returned.', $res->status, errorCode: 'invalid_login_response');
        }

        return [$token, $data['expireAt'] ?? null];
    }

    /** @return list<string> */
    private function secrets(): array
    {
        $out = [];
        if ($this->secretKey !== null) {
            $out[] = $this->secretKey->reveal();
            if ($this->appId !== null && $this->appId !== '') {
                $out[] = self::loginPayload($this->appId, $out[0])['base64Hashed'];
            }
        }
        if ($this->webhookSecret !== null) {
            $out[] = $this->webhookSecret->reveal();
        }

        return $out;
    }

    /** @param array<array-key, mixed> $options */
    private static function transport(array $options): Transport
    {
        $custom = $options['transport'] ?? null;
        if ($custom !== null) {
            if (!$custom instanceof Transport) {
                throw self::configError('transport must implement PayPetal\Http\Transport.', 'transport');
            }

            return $custom;
        }
        $client = $options['httpClient'] ?? null;
        if ($client === null) {
            $curl = $options['curlOptions'] ?? [];
            if (!is_array($curl)) {
                throw self::configError('curlOptions must be an array of CURLOPT_* options.', 'curlOptions');
            }
            $curlOptions = [];
            foreach ($curl as $k => $v) {
                if (!is_int($k)) {
                    throw self::configError('curlOptions keys must be CURLOPT_* constants.', 'curlOptions');
                }
                $curlOptions[$k] = $v;
            }

            return new CurlTransport($curlOptions);
        }
        if (!$client instanceof ClientInterface) {
            throw self::configError('httpClient must be a PSR-18 ClientInterface.', 'httpClient');
        }
        $requestFactory = $options['requestFactory'] ?? null;
        $streamFactory = $options['streamFactory'] ?? null;
        $detected = self::detectFactory($client);
        $requestFactory ??= $detected;
        $streamFactory ??= $detected;
        if (!$requestFactory instanceof RequestFactoryInterface || !$streamFactory instanceof StreamFactoryInterface) {
            throw self::configError('Pass PSR-17 "requestFactory" and "streamFactory" with your httpClient (for example new GuzzleHttp\Psr7\HttpFactory()).', 'requestFactory');
        }

        return new Psr18Transport($client, $requestFactory, $streamFactory);
    }

    private static function detectFactory(ClientInterface $client): ?object
    {
        if ($client instanceof RequestFactoryInterface && $client instanceof StreamFactoryInterface) {
            return $client; // Symfony's Psr18Client
        }
        if (class_exists(\GuzzleHttp\Psr7\HttpFactory::class)) {
            return new \GuzzleHttp\Psr7\HttpFactory();
        }

        return null;
    }

    private static function checkBaseUrl(mixed $url): string
    {
        if (!is_string($url)) {
            throw self::configError('baseUrl must be a string.', 'baseUrl');
        }
        $url = rtrim($url, '/');
        $p = parse_url($url);
        if ($p === false || !isset($p['scheme'], $p['host'])) {
            throw self::configError('baseUrl must be an absolute URL.', 'baseUrl');
        }
        if ($p['scheme'] !== 'https' && !($p['scheme'] === 'http' && in_array(strtolower($p['host']), self::LOCAL_HOSTS, true))) {
            throw self::configError('baseUrl must use https (http is allowed only for localhost).', 'baseUrl');
        }
        if (isset($p['user']) || isset($p['pass']) || isset($p['query']) || isset($p['fragment'])) {
            throw self::configError('baseUrl must not contain credentials, a query string or a fragment.', 'baseUrl');
        }

        return $url;
    }

    private static function env(string $name): ?string
    {
        $v = $_ENV[$name] ?? $_SERVER[$name] ?? getenv($name);
        if (!is_string($v) || trim($v) === '') {
            return null;
        }

        return trim($v);
    }

    private static function configError(string $message, string $param): ValidationException
    {
        return new ValidationException($message, null, 'validation_error', 'invalid_configuration', $param);
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return ['environment' => $this->environment, 'baseUrl' => $this->baseUrl, 'appId' => $this->appId, 'secretKey' => '[REDACTED]'];
    }

    /** @return array<never> */
    public function __serialize(): array
    {
        throw new \LogicException('PayPetalClient cannot be serialized (it holds credentials).');
    }

    public function __toString(): string
    {
        return sprintf('PayPetalClient(environment=%s, appId=%s)', $this->environment, $this->appId ?? 'null');
    }
}
