<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Requester;
use PayPetal\Internal\Validate as V;
use PayPetal\Page;
use PayPetal\PayPetalObject;
use PayPetal\WithResponse;

abstract class AbstractResource
{
    /** @internal */
    final public function __construct(protected readonly Requester $requester)
    {
    }

    /**
     * Returns a proxy whose methods return {@see \PayPetal\ApiResponse} (data plus HTTP status and headers):
     * `$client->payouts->withResponse()->retrieve($id)->headers['x-ratelimit-remaining']`.
     *
     * @return WithResponse<$this>
     */
    public function withResponse(): WithResponse
    {
        return new WithResponse($this, $this->requester);
    }

    /**
     * @template T
     *
     * @param \Closure(mixed): T $wrap
     *
     * @return T
     */
    protected function call(#[\SensitiveParameter] RequestSpec $spec, \Closure $wrap): mixed
    {
        return $wrap($this->requester->request($spec)->data);
    }

    /**
     * @template T of PayPetalObject
     *
     * @param class-string<T>          $class
     * @param array<array-key, mixed>  $params
     * @param array<string, string>    $extra
     *
     * @return Page<T>
     */
    protected function listPage(string $path, string $class, array $params, array $extra = []): Page
    {
        $pageParams = V::pageParams($params);
        $fetch = function (array $p) use ($path, $extra): mixed {
            $query = $extra;
            foreach ($p as $k => $v) {
                if (is_string($k) && is_int($v)) {
                    $query[$k] = $v;
                }
            }

            return $this->requester->request(new RequestSpec('GET', $path, 'read', $query))->data;
        };

        return new Page($fetch($pageParams), $pageParams, self::wrap($class), $fetch);
    }

    /**
     * @template T of PayPetalObject
     *
     * @param class-string<T> $class
     *
     * @return \Closure(mixed): T
     */
    protected static function wrap(string $class, ?string $key = null, ?string $value = null): \Closure
    {
        return static function (mixed $d) use ($class, $key, $value): PayPetalObject {
            $data = is_array($d) && ($d === [] || !array_is_list($d)) ? $d : [];
            if ($key !== null) {
                $data[$key] = $value;
            }

            return new $class($data);
        };
    }

    /**
     * @template T of PayPetalObject
     *
     * @param class-string<T> $class
     *
     * @return \Closure(mixed): list<T>
     */
    protected static function wrapList(string $class): \Closure
    {
        return static fn (mixed $d): array => is_array($d)
            ? array_values(array_map(static fn (mixed $x): PayPetalObject => new $class(is_array($x) ? $x : []), $d))
            : [];
    }

    /** @return \Closure(mixed): string */
    protected static function str(): \Closure
    {
        return static fn (mixed $d): string => is_string($d) ? $d : (is_scalar($d) ? (string) $d : '');
    }

    /** @return array<string, string> */
    public function __debugInfo(): array
    {
        return [];
    }
}
