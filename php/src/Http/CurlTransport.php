<?php

declare(strict_types=1);

namespace PayPetal\Http;

/**
 * The default transport, built on ext-curl. Reuses one connection between requests and never follows redirects.
 */
final class CurlTransport implements Transport
{
    /** cURL errors that happen before any request byte is sent. */
    private const NOT_SENT_ERRORS = [
        1,  // unsupported protocol
        3,  // malformed URL
        5,  // could not resolve proxy
        6,  // could not resolve host
        7,  // could not connect
        35, // TLS handshake failed
        51, // peer certificate invalid
        58, // client certificate problem
        60, // peer certificate cannot be authenticated
        77, // CA bundle problem
        83, // issuer check failed
        90, // pinned key mismatch
    ];

    private ?\CurlHandle $handle = null;

    /**
     * @param array<int, mixed> $curlOptions extra CURLOPT_* options (for example a proxy). Options that would
     *                                       follow redirects are ignored.
     */
    public function __construct(private readonly array $curlOptions = [])
    {
        if (!\extension_loaded('curl')) {
            throw new \LogicException('ext-curl is not installed. Install it, or pass a PSR-18 client as "httpClient".');
        }
    }

    public function send(
        string $method,
        string $url,
        #[\SensitiveParameter] array $headers,
        #[\SensitiveParameter] ?string $body,
        float $timeoutSeconds,
    ): TransportResponse {
        $ch = $this->handle ??= curl_init();
        curl_reset($ch);

        $lines = [];
        foreach ($headers as $name => $value) {
            $lines[] = $name . ': ' . $value;
        }
        $lines[] = 'Expect:';
        $responseHeaders = [];
        $ms = max(1, (int) ceil($timeoutSeconds * 1000));

        $options = $this->curlOptions;
        $options[CURLOPT_URL] = $url;
        $options[CURLOPT_CUSTOMREQUEST] = $method;
        $options[CURLOPT_HTTPHEADER] = $lines;
        $options[CURLOPT_RETURNTRANSFER] = true;
        $options[CURLOPT_FOLLOWLOCATION] = false;
        $options[CURLOPT_PROTOCOLS] = CURLPROTO_HTTPS | CURLPROTO_HTTP;
        $options[CURLOPT_TIMEOUT_MS] = $ms;
        $options[CURLOPT_CONNECTTIMEOUT_MS] = $ms;
        $options[CURLOPT_NOSIGNAL] = true;
        $options[CURLOPT_ENCODING] = '';
        $options[CURLOPT_HEADERFUNCTION] = static function ($_, string $line) use (&$responseHeaders): int {
            $parts = explode(':', $line, 2);
            if (count($parts) === 2) {
                $responseHeaders[strtolower(trim($parts[0]))] = trim($parts[1]);
            } elseif (str_starts_with($line, 'HTTP/')) {
                $responseHeaders = []; // a new response (e.g. after 100 Continue)
            }

            return strlen($line);
        };
        if ($body !== null) {
            $options[CURLOPT_POSTFIELDS] = $body;
        } elseif ($method === 'GET') {
            $options[CURLOPT_HTTPGET] = true;
            unset($options[CURLOPT_CUSTOMREQUEST]);
        }
        curl_setopt_array($ch, $options);

        $result = curl_exec($ch);
        if ($result === false || !is_string($result)) {
            $errno = curl_errno($ch);
            $pretransfer = (float) curl_getinfo($ch, CURLINFO_PRETRANSFER_TIME);
            if (in_array($errno, self::NOT_SENT_ERRORS, true) || ($errno === 28 && $pretransfer == 0.0)) {
                throw new TransportException(TransportException::NOT_SENT, 'cURL error ' . $errno);
            }
            if ($errno === 28) {
                throw new TransportException(TransportException::TIMEOUT, 'cURL error 28');
            }
            throw new TransportException(TransportException::RESET, 'cURL error ' . $errno);
        }

        return new TransportResponse((int) curl_getinfo($ch, CURLINFO_RESPONSE_CODE), $responseHeaders, $result);
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return ['transport' => 'curl'];
    }
}
