"""Pages and auto-paging iterators."""

from __future__ import annotations

from collections.abc import AsyncIterator, Awaitable, Callable, Generator, Iterator, Mapping
from typing import Any, Generic, TypeVar

T = TypeVar("T")

MAX_AUTO_PAGES = 10_000


def _identity(item: Any) -> str | None:
    getter: Callable[[str], Any] = (item.get if isinstance(item, Mapping) else lambda _k: None)  # pyright: ignore[reportUnknownMemberType, reportUnknownVariableType]
    for k in ("id", "reference", "customerId", "recordId", "idempotencyKey"):
        v = getter(k)
        if isinstance(v, str) and v:
            return f"{k}:{v}"
    cust = getter("customer")
    if isinstance(cust, Mapping):
        cid = cust.get("customerId")  # pyright: ignore[reportUnknownMemberType, reportUnknownVariableType]
        if isinstance(cid, str):
            return f"customer:{cid}"
    return None


class _PageBase(Generic[T]):
    data: list[T]
    """Items on this page."""
    total_elements: int
    total_pages: int
    page: int
    """1-based number of this page."""
    size: int

    def __init__(self, raw: Any, params: dict[str, int], wrap: Callable[[Any], T]) -> None:
        raw_map: Mapping[str, Any] = raw if isinstance(raw, Mapping) else {}  # pyright: ignore[reportUnknownVariableType]
        content = raw_map.get("content")
        self.data = [wrap(x) for x in content] if isinstance(content, list) else []  # pyright: ignore[reportUnknownVariableType]
        te = raw_map.get("totalElements")
        tp = raw_map.get("totalPages")
        ps = raw_map.get("pageSize")
        self.total_elements = te if isinstance(te, int) else len(self.data)
        self.total_pages = tp if isinstance(tp, int) else 1
        self.page = params.get("page", 1)
        self.size = ps if isinstance(ps, int) else params.get("size", len(self.data))
        self._params = params
        self._wrap = wrap

    def has_next_page(self) -> bool:
        return bool(self.data) and self.page < self.total_pages

    def _next_params(self) -> dict[str, int]:
        return {**self._params, "page": self.page + 1}

    def __len__(self) -> int:
        return len(self.data)

    def __repr__(self) -> str:
        return (
            f"{type(self).__name__}(page={self.page}, size={self.size}, total_pages={self.total_pages}, "
            f"total_elements={self.total_elements}, data={self.data!r})"
        )


class Page(_PageBase[T]):
    """One page of results. ``for item in page`` yields this page's items;
    ``page.auto_paging_iter()`` walks every following page too."""

    def __init__(self, raw: Any, params: dict[str, int], wrap: Callable[[Any], T],
                 fetch: Callable[[dict[str, int]], Any]) -> None:
        super().__init__(raw, params, wrap)
        self._fetch = fetch

    def __iter__(self) -> Iterator[T]:
        return iter(self.data)

    def get_next_page(self) -> Page[T] | None:
        if not self.has_next_page():
            return None
        params = self._next_params()
        return Page(self._fetch(params), params, self._wrap, self._fetch)

    def auto_paging_iter(self) -> Iterator[T]:
        """Yields every item from this page onwards. Lists are newest-first, so items can shift between pages
        while you iterate: duplicates are skipped, and items created mid-walk may be missed."""
        seen: set[str] = set()
        page: Page[T] | None = self
        count = 0
        while page is not None and count < MAX_AUTO_PAGES:
            for item in page.data:
                ident = _identity(item)
                if ident is not None:
                    if ident in seen:
                        continue
                    seen.add(ident)
                yield item
            count += 1
            page = page.get_next_page()


class AsyncPage(_PageBase[T]):
    """One page of results from the async client. ``async for item in page.auto_paging_iter()`` walks all pages."""

    def __init__(self, raw: Any, params: dict[str, int], wrap: Callable[[Any], T],
                 fetch: Callable[[dict[str, int]], Awaitable[Any]]) -> None:
        super().__init__(raw, params, wrap)
        self._fetch = fetch

    def __iter__(self) -> Iterator[T]:
        return iter(self.data)

    async def get_next_page(self) -> AsyncPage[T] | None:
        if not self.has_next_page():
            return None
        params = self._next_params()
        return AsyncPage(await self._fetch(params), params, self._wrap, self._fetch)

    async def auto_paging_iter(self) -> AsyncIterator[T]:
        seen: set[str] = set()
        page: AsyncPage[T] | None = self
        count = 0
        while page is not None and count < MAX_AUTO_PAGES:
            for item in page.data:
                ident = _identity(item)
                if ident is not None:
                    if ident in seen:
                        continue
                    seen.add(ident)
                yield item
            count += 1
            page = await page.get_next_page()


class AsyncPageRequest(Generic[T]):
    """What the async client's ``list`` methods return.

    ``await client.payouts.list()`` gives the first :class:`AsyncPage`; ``async for item in client.payouts.list()``
    (or ``.auto_paging_iter()``) walks every page. Each ``await`` or iteration sends a new request.
    """

    def __init__(self, first: Callable[[], Awaitable[AsyncPage[T]]]) -> None:
        self._first = first

    def __await__(self) -> Generator[Any, None, AsyncPage[T]]:
        return self._first().__await__()

    async def auto_paging_iter(self) -> AsyncIterator[T]:
        page = await self._first()
        async for item in page.auto_paging_iter():
            yield item

    def __aiter__(self) -> AsyncIterator[T]:
        return self.auto_paging_iter()

    def __repr__(self) -> str:
        return "AsyncPageRequest()"
