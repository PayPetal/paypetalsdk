<?php

declare(strict_types=1);

namespace PayPetal\Internal;

use PayPetal\ApiResponse;
use PayPetal\Exception\AuthenticationException;
use PayPetal\Exception\ConflictException;
use PayPetal\Exception\ConnectionException;
use PayPetal\Exception\InvalidRequestException;
use PayPetal\Exception\NotFoundException;
use PayPetal\Exception\PaymentException;
use PayPetal\Exception\PayPetalException;
use PayPetal\Exception\RateLimitException;
use PayPetal\Exception\ServerException;
use PayPetal\Exception\ValidationException;
use PayPetal\Http\Transport;
use PayPetal\Http\TransportException;
use PayPetal\Http\TransportResponse;
use PayPetal\TokenStore\StoredToken;
use Psr\Log\LoggerInterface;

/**
 * Authentication, retries and error mapping.
 *
 * @internal
 */
final class Requester
{
    public const BACKOFF_BASE_S = 0.5;
    public const BACKOFF_CAP_S = 8.0;
    public const LOGIN_PATH = '/api/auth/login';

    private const BY_TYPE = [
        'validation_error' => ValidationException::class,
        'resource_not_found' => NotFoundException::class,
        'not_found_error' => NotFoundException::class,
        'conflict_error' => ConflictException::class,
        'payment_error' => PaymentException::class,
        'authentication_error' => AuthenticationException::class,
        'rate_limit_error' => RateLimitException::class,
        'invalid_request_error' => InvalidRequestException::class,
        'server_error' => ServerException::class,
        'api_error' => ServerException::class,
    ];

    public ?TokenManager $tokens = null;

    /** @var ApiResponse<mixed>|null */
    private ?ApiResponse $last = null;

    /**
     * @param \Closure(): list<string> $secrets values to scrub from any message
     */
    public function __construct(
        private readonly Transport $transport,
        private readonly string $baseUrl,
        private readonly float $timeout,
        private readonly int $maxRetries,
        private readonly float $maxRetryAfter,
        private readonly string $userAgent,
        private readonly Clock $clock,
        private readonly \Closure $secrets,
        private readonly ?LoggerInterface $logger,
    ) {
    }

    /** @return ApiResponse<mixed>|null */
    public function lastResponse(): ?ApiResponse
    {
        return $this->last;
    }

    /**
     * @return ApiResponse<mixed>
     *
     * @throws PayPetalException
     */
    public function request(#[\SensitiveParameter] RequestSpec $spec): ApiResponse
    {
        $specBody = $spec->body();
        try {
            $body = $specBody === null ? null : Json::encode($specBody);
        } catch (\JsonException) {
            throw new ValidationException('The request contains text that is not valid UTF-8.', null, 'validation_error', 'invalid_encoding', null, $spec->reference);
        }
        $url = $this->baseUrl . $spec->path;
        if ($spec->query !== null && $spec->query !== []) {
            $url .= '?' . http_build_query($spec->query, '', '&', PHP_QUERY_RFC3986);
        }
        $retries = 0;
        $reauthed = false;
        while (true) {
            $token = null;
            if (!$spec->noAuth) {
                $tokens = $this->tokens ?? throw new \LogicException('no token manager');
                try {
                    $token = $tokens->getToken();
                } catch (PayPetalException $err) {
                    $err->pinReference($spec->reference);
                    throw $err;
                }
            }

            $res = null;
            $failure = TransportException::RESET;
            try {
                $res = $this->transport->send($spec->method, $url, $this->headers($token, $body !== null), $body, $this->timeout);
            } catch (TransportException $e) {
                $failure = $e->kind;
            }
            // Handled outside the catch block, so SDK errors never chain to transport exceptions.
            if ($res === null) {
                $mayHaveRun = $failure !== TransportException::NOT_SENT;
                if ((!$mayHaveRun || $spec->policy !== 'unsafe') && $retries < $this->maxRetries) {
                    $delay = $this->backoff($retries);
                    $this->log('retry', $spec, ['attempt' => $retries + 1, 'delay' => round($delay, 3), 'reason' => $failure]);
                    $retries++;
                    $this->clock->sleep($delay);
                    continue;
                }
                throw $this->connectionError($spec, $failure, $mayHaveRun && $spec->policy !== 'read');
            }
            $this->log('response', $spec, ['status' => $res->status]);

            if ($res->status === 401 && !$spec->noAuth && $token !== null && !$reauthed) {
                $reauthed = true;
                $this->tokens?->invalidate($token);
                $this->log('relogin', $spec, []);
                continue;
            }

            if ($res->status === 429) {
                $ra = self::parseRetryAfter($res->headers['retry-after'] ?? null, $this->clock->now());
                if ($retries < $this->maxRetries && ($ra === null || $ra <= $this->maxRetryAfter)) {
                    $delay = $ra !== null ? (float) $ra : $this->backoff($retries);
                    $this->log('retry', $spec, ['attempt' => $retries + 1, 'delay' => $delay, 'reason' => 'rate_limited']);
                    $retries++;
                    $this->clock->sleep($delay);
                    continue;
                }
                throw $this->apiError($spec, $res, false);
            }

            $ok = $this->success($res);
            if ($ok !== null) {
                if (!$spec->noAuth) {
                    $this->last = $ok; // never keep the login response: it holds the access token
                }

                return $ok;
            }
            $gatewayOrServer = $res->status >= 500 || ($res->status >= 200 && $res->status < 300);
            if ($gatewayOrServer && $spec->policy !== 'unsafe' && $retries < $this->maxRetries && $res->status !== 501) {
                $delay = $this->backoff($retries);
                $this->log('retry', $spec, ['attempt' => $retries + 1, 'delay' => round($delay, 3), 'reason' => 'http_' . $res->status]);
                $retries++;
                $this->clock->sleep($delay);
                continue;
            }
            throw $this->apiError($spec, $res, $gatewayOrServer && $spec->policy !== 'read');
        }
    }

    private function backoff(int $retryIndex): float
    {
        $ceiling = min(self::BACKOFF_CAP_S, self::BACKOFF_BASE_S * (2 ** $retryIndex));

        return $this->clock->random() * $ceiling;
    }

    /** @return array<string, string> */
    private function headers(?StoredToken $token, bool $hasBody): array
    {
        $h = ['accept' => 'application/json', 'user-agent' => $this->userAgent];
        if ($hasBody) {
            $h['content-type'] = 'application/json';
        }
        if ($token !== null) {
            $h['authorization'] = 'Bearer ' . $token->accessToken();
        }

        return $h;
    }

    /** @param array<string, scalar> $fields */
    private function log(string $event, RequestSpec $spec, array $fields): void
    {
        if ($this->logger === null) {
            return;
        }
        $extra = '';
        foreach ($fields as $k => $v) {
            $extra .= ' ' . $k . '=' . (is_bool($v) ? ($v ? 'true' : 'false') : (string) $v);
        }
        $this->logger->debug(
            'paypetal ' . $event . ' ' . $spec->method . ' ' . $spec->path . $extra,
            ['event' => $event, 'method' => $spec->method, 'path' => $spec->path] + $fields,
        );
    }

    /** @return ApiResponse<mixed>|null */
    private function success(TransportResponse $res): ?ApiResponse
    {
        if ($res->status < 200 || $res->status >= 300) {
            return null;
        }
        [$ok, $env] = self::parseBody($res->body);
        if (!$ok || !is_array($env) || array_is_list($env) || ($env['status'] ?? null) !== 'success') {
            return null;
        }

        return new ApiResponse(
            Json::normalizeMetadata($env['responseData'] ?? null),
            $res->status,
            $res->headers,
            is_string($env['responseCode'] ?? null) ? $env['responseCode'] : null,
            is_string($env['message'] ?? null) ? $env['message'] : null,
        );
    }

    /** @return array{0: bool, 1: mixed} */
    private static function parseBody(#[\SensitiveParameter] string $text): array
    {
        if ($text === '') {
            return [false, null];
        }
        try {
            $v = Json::decode($text);
        } catch (\JsonException) {
            return [false, null];
        }

        return [is_array($v), $v];
    }

    private function outcomeMessage(string $base, RequestSpec $spec): string
    {
        $hint = $spec->checkHint !== null
            ? ' Check its state with ' . $spec->checkHint . ' before retrying.'
            : ' Check its state before retrying.';

        return $base . ' The request may have succeeded.' . $hint;
    }

    private function connectionError(RequestSpec $spec, string $kind, bool $outcomeUnknown): ConnectionException
    {
        $base = match ($kind) {
            TransportException::NOT_SENT => 'Could not connect to PayPetal (the request was not sent).',
            TransportException::TIMEOUT => 'Timed out waiting for PayPetal to respond.',
            default => 'The connection to PayPetal failed before a response was received.',
        };
        $message = $outcomeUnknown ? $this->outcomeMessage($base, $spec) : $base;
        $code = match ($kind) {
            TransportException::NOT_SENT => 'connection_failed',
            TransportException::TIMEOUT => 'timeout',
            default => 'connection_reset',
        };

        return new ConnectionException($this->scrub($message), null, null, $code, null, $spec->reference, $outcomeUnknown);
    }

    private function apiError(RequestSpec $spec, #[\SensitiveParameter] TransportResponse $res, bool $ambiguous): PayPetalException
    {
        [$parsed, $value] = self::parseBody($res->body);
        $env = $parsed && is_array($value) && !array_is_list($value) ? $value : null;
        $data = is_array($env['responseData'] ?? null) ? $env['responseData'] : null;
        $type = is_string($data['type'] ?? null) ? $data['type'] : null;
        $code = is_string($data['code'] ?? null) ? $data['code'] : ($parsed ? null : 'non_json_response');
        $param = is_string($data['param'] ?? null) ? $data['param'] : null;
        $status = $res->status;
        if (is_string($data['message'] ?? null)) {
            $message = $data['message'];
        } elseif (is_string($env['message'] ?? null)) {
            $message = $env['message'];
        } elseif ($parsed) {
            $message = 'PayPetal returned HTTP ' . $status . '.';
        } else {
            $message = 'PayPetal returned HTTP ' . $status . ' with a non-JSON body.';
        }

        $special = ($code !== null && in_array($code, $spec->outcomeUnknownCodes, true)) || ($spec->outcomeUnknownOn5xx && $status >= 500);
        $outcomeUnknown = $spec->method !== 'GET' && ($ambiguous || $special);
        if ($outcomeUnknown) {
            $message = $this->outcomeMessage($message, $spec);
        }

        $class = self::classFor($type, $status);
        if ($spec->noAuth && $spec->path === self::LOGIN_PATH && $status !== 429 && $status < 500) {
            $class = AuthenticationException::class;
        }
        if (!$parsed && $status < 500 && !in_array($status, [429, 401, 404], true)) {
            $class = ServerException::class;
        }
        $raw = $parsed ? $this->scrubDeep($data) : $this->scrub(substr($res->body, 0, 500));
        $err = new $class($this->scrub($message), $status, $type, $code, $param, $spec->reference, $outcomeUnknown, $res->headers, $raw);
        if ($err instanceof RateLimitException) {
            $err->setRetryAfter(self::parseRetryAfter($res->headers['retry-after'] ?? null, $this->clock->now()));
        }

        return $err;
    }

    /** @return class-string<PayPetalException> */
    public static function classFor(?string $type, ?int $status): string
    {
        if ($status === 429) {
            return RateLimitException::class;
        }
        if ($status === 401) {
            return AuthenticationException::class;
        }
        if ($type !== null && isset(self::BY_TYPE[$type])) {
            return self::BY_TYPE[$type];
        }

        return match (true) {
            $status === null => ConnectionException::class,
            $status === 404 => NotFoundException::class,
            $status === 409 => ConflictException::class,
            $status === 403 => AuthenticationException::class,
            $status >= 500 => ServerException::class,
            $status >= 400 => InvalidRequestException::class,
            default => ServerException::class,
        };
    }

    public static function parseRetryAfter(?string $value, ?float $now = null): ?int
    {
        if ($value === null) {
            return null;
        }
        $v = trim($value);
        if ($v !== '' && ctype_digit($v)) {
            return (int) $v;
        }
        $ts = strtotime($v);
        if ($ts === false || $v === '') {
            return null;
        }

        return max(0, (int) ceil($ts - ($now ?? microtime(true))));
    }

    public function scrub(string $text): string
    {
        foreach (($this->secrets)() as $s) {
            if (strlen($s) >= 4) {
                $text = str_replace($s, '[REDACTED]', $text);
            }
        }

        return $text;
    }

    private function scrubDeep(mixed $value): mixed
    {
        if (is_string($value)) {
            return $this->scrub($value);
        }
        if (is_array($value)) {
            return array_map($this->scrubDeep(...), $value);
        }

        return $value;
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['baseUrl' => $this->baseUrl];
    }
}
