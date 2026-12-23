<?php

declare(strict_types=1);

namespace PayPetal;

/**
 * One page of results. `foreach ($page as $item)` walks this page only; `autoPagingIterator()` walks every page
 * from this one onwards.
 *
 * @template T
 *
 * @implements \IteratorAggregate<int, T>
 */
final class Page implements \IteratorAggregate, \Countable
{
    public const MAX_AUTO_PAGES = 10_000;

    /** @var list<T> Items on this page. */
    public readonly array $data;
    public readonly int $totalElements;
    public readonly int $totalPages;
    /** 1-based number of this page. */
    public readonly int $page;
    public readonly int $size;

    /**
     * @internal
     *
     * @param array<string, int>                          $params
     * @param \Closure(mixed): T                          $wrap
     * @param \Closure(array<string, int>): mixed         $fetch
     */
    public function __construct(
        mixed $raw,
        private readonly array $params,
        private readonly \Closure $wrap,
        private readonly \Closure $fetch,
    ) {
        $raw = is_array($raw) ? $raw : [];
        $content = $raw['content'] ?? null;
        $this->data = is_array($content) ? array_values(array_map($wrap, $content)) : [];
        $this->totalElements = is_int($raw['totalElements'] ?? null) ? $raw['totalElements'] : count($this->data);
        $this->totalPages = is_int($raw['totalPages'] ?? null) ? $raw['totalPages'] : 1;
        $this->page = $params['page'] ?? 1;
        $this->size = is_int($raw['pageSize'] ?? null) ? $raw['pageSize'] : ($params['size'] ?? count($this->data));
    }

    public function hasNextPage(): bool
    {
        return $this->data !== [] && $this->page < $this->totalPages;
    }

    /** @return self<T>|null */
    public function getNextPage(): ?self
    {
        if (!$this->hasNextPage()) {
            return null;
        }
        $params = ['page' => $this->page + 1] + $this->params;

        return new self(($this->fetch)($params), $params, $this->wrap, $this->fetch);
    }

    /**
     * Yields every item from this page onwards, fetching pages as needed.
     *
     * Lists are newest-first, so items can shift between pages while you iterate: duplicates are skipped, and
     * items created during the walk may be missed.
     *
     * @return \Generator<int, T>
     */
    public function autoPagingIterator(): \Generator
    {
        $seen = [];
        $page = $this;
        $count = 0;
        while ($page !== null && $count < self::MAX_AUTO_PAGES) {
            foreach ($page->data as $item) {
                $id = self::identity($item);
                if ($id !== null) {
                    if (isset($seen[$id])) {
                        continue;
                    }
                    $seen[$id] = true;
                }
                yield $item;
            }
            $count++;
            $page = $page->getNextPage();
        }
    }

    private static function identity(mixed $item): ?string
    {
        if (!$item instanceof \ArrayAccess) {
            return null;
        }
        foreach (['id', 'reference', 'customerId', 'recordId', 'idempotencyKey'] as $k) {
            $v = $item[$k];
            if (is_string($v) && $v !== '') {
                return $k . ':' . $v;
            }
        }
        $customer = $item['customer'];
        if ($customer instanceof \ArrayAccess && is_string($customer['customerId'])) {
            return 'customer:' . $customer['customerId'];
        }

        return null;
    }

    /** @return \ArrayIterator<int, T> */
    public function getIterator(): \ArrayIterator
    {
        return new \ArrayIterator($this->data);
    }

    public function count(): int
    {
        return count($this->data);
    }

    /** @return array<string, mixed> */
    public function __debugInfo(): array
    {
        return ['page' => $this->page, 'size' => $this->size, 'totalPages' => $this->totalPages,
            'totalElements' => $this->totalElements, 'data' => $this->data];
    }
}
