package paypetal

import (
	"context"
	"fmt"
	"iter"
)

type service struct {
	r *requester
}

// object sends spec and decodes the response data into a *T.
func object[T any](ctx context.Context, s service, spec *requestSpec, opts []CallOption) (*T, error) {
	res, err := s.r.request(ctx, spec)
	if err != nil {
		return nil, err
	}
	capture(opts, res)
	m, _ := res.data.(map[string]any)
	if m == nil {
		m = map[string]any{}
	}
	return decode[T](m), nil
}

// objectWith is object, with key set to value in the data (the reference the SDK pinned).
func objectWith[T any](ctx context.Context, s service, spec *requestSpec, key, value string,
	opts []CallOption) (*T, error) {
	res, err := s.r.request(ctx, spec)
	if err != nil {
		return nil, err
	}
	capture(opts, res)
	m := map[string]any{}
	if d, ok := res.data.(map[string]any); ok {
		for k, v := range d {
			m[k] = v
		}
	}
	m[key] = value
	return decode[T](m), nil
}

func listOf[T any](ctx context.Context, s service, spec *requestSpec, opts []CallOption) ([]*T, error) {
	res, err := s.r.request(ctx, spec)
	if err != nil {
		return nil, err
	}
	capture(opts, res)
	out := []*T{}
	if items, ok := res.data.([]any); ok {
		for _, x := range items {
			if m, ok := x.(map[string]any); ok {
				out = append(out, decode[T](m))
			}
		}
	}
	return out, nil
}

func message(ctx context.Context, s service, spec *requestSpec, opts []CallOption) (string, error) {
	res, err := s.r.request(ctx, spec)
	if err != nil {
		return "", err
	}
	capture(opts, res)
	switch d := res.data.(type) {
	case string:
		return d, nil
	case nil:
		return "", nil
	default:
		return fmt.Sprint(d), nil
	}
}

func list[T any](ctx context.Context, s service, path string, params *ListParams, extra [][2]string,
	opts []CallOption) (*Page[T], error) {
	first, err := pageQuery(params)
	if err != nil {
		return nil, err
	}
	fetch := func(ctx context.Context, q [][2]string) (any, error) {
		spec := &requestSpec{method: "GET", path: path, policy: policyRead, query: append(append([][2]string{},
			extra...), q...)}
		res, err := s.r.request(ctx, spec)
		if err != nil {
			return nil, err
		}
		return res.data, nil
	}
	spec := &requestSpec{method: "GET", path: path, policy: policyRead,
		query: append(append([][2]string{}, extra...), first...)}
	res, err := s.r.request(ctx, spec)
	if err != nil {
		return nil, err
	}
	capture(opts, res)
	return newPage[T](res.data, first, fetch), nil
}

// autoPage lists the first page and yields every item from there on.
func autoPage[T any](ctx context.Context, first func() (*Page[T], error)) iter.Seq2[*T, error] {
	return func(yield func(*T, error) bool) {
		p, err := first()
		if err != nil {
			yield(nil, err)
			return
		}
		for item, err := range p.All(ctx) {
			if !yield(item, err) {
				return
			}
		}
	}
}
