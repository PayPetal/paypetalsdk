<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Exception\ValidationException;
use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\Customer;
use PayPetal\Page;

final class Customers extends AbstractResource
{
    /**
     * Creates a customer. Not retried automatically after a timeout or server error: a lost response throws
     * with `isOutcomeUnknown()` true; list your customers before trying again.
     *
     * @param array{fullname: string, email: string, phoneNumber: string} $params
     */
    public function create(array $params): Customer
    {
        V::keys($params, ['fullname', 'email', 'phoneNumber']);
        $body = [
            'fullname' => V::required($params['fullname'] ?? null, 'fullname'),
            'email' => V::required($params['email'] ?? null, 'email'),
            'phoneNumber' => V::required($params['phoneNumber'] ?? null, 'phoneNumber'),
        ];

        return $this->call(new RequestSpec('POST', '/api/v1/customer', 'unsafe', body: $body, checkHint: '$client->customers->list()'), self::wrap(Customer::class));
    }

    public function retrieve(string $customerId): Customer
    {
        return $this->call(new RequestSpec('GET', '/api/v1/customer/' . V::path($customerId, 'customerId'), 'read'), self::wrap(Customer::class));
    }

    /**
     * Changes only the fields you pass.
     *
     * @param array{fullname?: string, email?: string, phoneNumber?: string} $params
     */
    public function update(string $customerId, array $params): Customer
    {
        V::keys($params, ['fullname', 'email', 'phoneNumber']);
        $body = [];
        foreach (['fullname', 'email', 'phoneNumber'] as $k) {
            $s = V::optional($params[$k] ?? null, $k);
            if ($s !== null) {
                $body[$k] = $s;
            }
        }
        if ($body === []) {
            throw new ValidationException('Pass at least one field to update.', null, 'validation_error', 'missing_parameter');
        }

        return $this->call(
            new RequestSpec('PUT', '/api/v1/customer/' . V::path($customerId, 'customerId'), 'unsafe', body: $body, checkHint: '$client->customers->retrieve($customerId)'),
            self::wrap(Customer::class),
        );
    }

    /** Deletes a customer. Returns PayPetal's confirmation message. */
    public function delete(string $customerId): string
    {
        return $this->call(
            new RequestSpec('DELETE', '/api/v1/customer/' . V::path($customerId, 'customerId'), 'unsafe', checkHint: '$client->customers->retrieve($customerId)'),
            self::str(),
        );
    }

    /**
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<Customer>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/customer/all', Customer::class, $params);
    }
}
