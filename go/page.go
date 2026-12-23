package paypetal

import (
	"context"
	"fmt"
	"iter"
	"strconv"

	"github.com/PayPetal/paypetal-go/internal/jsonx"
)

// maxAutoPages bounds an auto-paging walk.
const maxAutoPages = 10_000

// Page is one page of results.
type Page[T any] struct {
	Data          []*T
	Page          int // 1-based
	Size          int
	TotalPages    int
	TotalElements int64

	raws  []map[string]any
	query [][2]string
	fetch func(ctx context.Context, query [][2]string) (any, error)
}

func newPage[T any](raw any, query [][2]string, fetch func(context.Context, [][2]string) (any, error)) *Page[T] {
	m, _ := raw.(map[string]any)
	p := &Page[T]{query: query, fetch: fetch, Page: 1, TotalPages: 1}
	if content, ok := m["content"].([]any); ok {
		for _, x := range content {
			if item, ok := x.(map[string]any); ok {
				p.Data = append(p.Data, decode[T](item))
				p.raws = append(p.raws, item)
			}
		}
	}
	p.TotalElements = int64(len(p.Data))
	if n, ok := m["totalElements"].(int64); ok {
		p.TotalElements = n
	}
	if n, ok := asInt(m["totalPages"]); ok {
		p.TotalPages = n
	}
	p.Size = len(p.Data)
	for _, kv := range query {
		n, _ := strconv.Atoi(kv[1])
		switch kv[0] {
		case "page":
			p.Page = n
		case "size":
			p.Size = n
		}
	}
	if n, ok := asInt(m["pageSize"]); ok {
		p.Size = n
	}
	return p
}

func asInt(v any) (int, bool) {
	n, ok := v.(int64)
	if !ok || int64(int(n)) != n {
		return 0, false
	}
	return int(n), true
}

// HasNextPage reports whether another page follows.
func (p *Page[T]) HasNextPage() bool {
	return p != nil && len(p.Data) > 0 && p.Page < p.TotalPages
}

// NextPage fetches the next page. It returns nil, nil if this is the last page.
func (p *Page[T]) NextPage(ctx context.Context) (*Page[T], error) {
	if !p.HasNextPage() {
		return nil, nil
	}
	next := make([][2]string, 0, len(p.query)+1)
	for _, kv := range p.query {
		if kv[0] != "page" {
			next = append(next, kv)
		}
	}
	next = append([][2]string{{"page", strconv.Itoa(p.Page + 1)}}, next...)
	raw, err := p.fetch(ctx, next)
	if err != nil {
		return nil, err
	}
	return newPage[T](raw, next, p.fetch), nil
}

// All yields every item from this page onwards, fetching pages as needed. Stop by breaking out of the
// loop. Lists are newest-first, so items can shift between pages while you iterate: duplicates are
// skipped, and items created mid-walk may be missed. If a page fails to load, the error is yielded
// once with a nil item and the walk ends.
func (p *Page[T]) All(ctx context.Context) iter.Seq2[*T, error] {
	return func(yield func(*T, error) bool) {
		seen := map[string]bool{}
		cur := p
		for pages := 1; cur != nil; pages++ {
			for i, item := range cur.Data {
				if id := identity(cur.raws[i]); id != "" {
					if seen[id] {
						continue
					}
					seen[id] = true
				}
				if !yield(item, nil) {
					return
				}
			}
			if pages >= maxAutoPages {
				return
			}
			next, err := cur.NextPage(ctx)
			if err != nil {
				yield(nil, err)
				return
			}
			cur = next
		}
	}
}

// String summarises the page.
func (p *Page[T]) String() string {
	return fmt.Sprintf("Page(page=%d, size=%d, totalPages=%d, totalElements=%d, items=%d)", p.Page, p.Size,
		p.TotalPages, p.TotalElements, len(p.Data))
}

func identity(m map[string]any) string {
	for _, k := range []string{"id", "reference", "customerId", "recordId", "idempotencyKey"} {
		if v, ok := m[k].(string); ok && v != "" {
			return k + ":" + v
		}
	}
	if c, ok := m["customer"].(map[string]any); ok {
		if v, ok := c["customerId"].(string); ok {
			return "customer:" + v
		}
	}
	return ""
}

func decode[T any](m map[string]any) *T {
	v := new(T)
	jsonx.Into(v, m)
	return v
}
