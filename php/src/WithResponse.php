<?php

declare(strict_types=1);

namespace PayPetal;

use PayPetal\Internal\Requester;

/**
 * Calls a resource method and returns the result with its HTTP metadata as an {@see ApiResponse}.
 *
 * @template R of object
 *
 * @mixin R
 */
final class WithResponse
{
    /**
     * @internal
     *
     * @param R $resource
     */
    public function __construct(private readonly object $resource, private readonly Requester $requester)
    {
    }

    /**
     * @param array<array-key, mixed> $arguments
     *
     * @return ApiResponse<mixed>
     */
    public function __call(string $name, #[\SensitiveParameter] array $arguments): ApiResponse
    {
        if (!method_exists($this->resource, $name) || $name === 'withResponse') {
            throw new \BadMethodCallException(sprintf('Unknown method %s::%s().', get_class($this->resource), $name));
        }
        $data = $this->resource->{$name}(...$arguments);
        $last = $this->requester->lastResponse();
        if ($last === null) {
            throw new \LogicException('No response was recorded.');
        }

        return new ApiResponse($data, $last->status, $last->headers, $last->responseCode, $last->message);
    }
}
