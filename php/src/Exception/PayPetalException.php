<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/**
 * Base class for every error the SDK throws.
 *
 * The subclass is chosen from the API's `type` field, then from the HTTP status, never from the message.
 * Branch on the class or on {@see getErrorCode()}, never on the message text.
 */
class PayPetalException extends \RuntimeException
{
    private ?int $httpStatus;
    private ?string $type;
    private ?string $errorCode;
    private ?string $param;
    private ?string $reference;
    private bool $outcomeUnknown;
    /** @var array<string, string> */
    private array $headers;
    private mixed $raw;

    /**
     * @param array<string, string> $headers
     */
    public function __construct(
        string $message,
        ?int $httpStatus = null,
        ?string $type = null,
        ?string $errorCode = null,
        ?string $param = null,
        ?string $reference = null,
        bool $outcomeUnknown = false,
        array $headers = [],
        mixed $raw = null,
    ) {
        // Never chained to a transport exception: those can carry the request and its Authorization header.
        parent::__construct($message, 0, null);
        $this->httpStatus = $httpStatus;
        $this->type = $type;
        $this->errorCode = $errorCode;
        $this->param = $param;
        $this->reference = $reference;
        $this->outcomeUnknown = $outcomeUnknown;
        $this->headers = $headers;
        $this->raw = $raw;
    }

    /** HTTP status of the response, or null when no response was received. */
    public function getHttpStatus(): ?int
    {
        return $this->httpStatus;
    }

    /** Error class reported by the API, such as `validation_error`. */
    public function getType(): ?string
    {
        return $this->type;
    }

    /** Machine-readable error code, such as `insufficient_balance`. Branch on this. */
    public function getErrorCode(): ?string
    {
        return $this->errorCode;
    }

    /** The request field the error refers to, when known. */
    public function getParam(): ?string
    {
        return $this->param;
    }

    /** The idempotency reference this call used (yours, or the one the SDK generated). Reuse it to retry. */
    public function getReference(): ?string
    {
        return $this->reference;
    }

    /**
     * True when the request may have taken effect even though it failed (a timeout or server error on a call
     * that is never retried automatically). Check the object's state before trying again.
     */
    public function isOutcomeUnknown(): bool
    {
        return $this->outcomeUnknown;
    }

    /** @return array<string, string> Response headers (lower-case names), when a response was received. */
    public function getHeaders(): array
    {
        return $this->headers;
    }

    /** The error `responseData` (or a body excerpt), for debugging. Never contains credentials. */
    public function getRaw(): mixed
    {
        return $this->raw;
    }

    /** @internal */
    public function pinReference(?string $reference): void
    {
        if ($reference === null || $this->reference === $reference) {
            return;
        }
        $this->reference = $reference;
        $this->outcomeUnknown = false;
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return [
            'message' => $this->getMessage(),
            'httpStatus' => $this->httpStatus,
            'type' => $this->type,
            'errorCode' => $this->errorCode,
            'param' => $this->param,
            'reference' => $this->reference,
            'outcomeUnknown' => $this->outcomeUnknown,
        ];
    }
}
