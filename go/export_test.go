package paypetal

import (
	"context"
	"time"
)

// Test seams for the fixture runner (package paypetal_test).

type TestFailure int

const (
	TestNotSent TestFailure = iota + 1
	TestTimeout
	TestReset
)

// TestResponse is a mock HTTP response; Failure set means a transport failure instead.
type TestResponse struct {
	Status  int
	Headers map[string]string
	Body    []byte
	Failure TestFailure
}

// TestTransport is a mock transport.
type TestTransport func(ctx context.Context, method, url string, headers map[string]string, body []byte) TestResponse

func (f TestTransport) send(ctx context.Context, method, url string, headers map[string]string, body []byte,
	_ time.Duration) (*transportResponse, *transportFailure) {
	lower := map[string]string{}
	for k, v := range headers {
		lower[toLower(k)] = v
	}
	r := f(ctx, method, url, lower, body)
	switch r.Failure {
	case TestNotSent:
		return nil, &transportFailure{kind: notSent}
	case TestTimeout:
		return nil, &transportFailure{kind: timedOut, mayHaveRun: true}
	case TestReset:
		return nil, &transportFailure{kind: reset, mayHaveRun: true}
	}
	return &transportResponse{status: r.Status, headers: r.Headers, body: r.Body}, nil
}

func toLower(s string) string {
	b := []byte(s)
	for i, c := range b {
		if 'A' <= c && c <= 'Z' {
			b[i] = c + 32
		}
	}
	return string(b)
}

// TestClock is a fake clock.
type TestClock interface {
	Now() time.Time
	Sleep(ctx context.Context, d time.Duration) error
	Random() float64
}

// NewTestClient builds a client with a mock transport and clock, and no environment variables.
func NewTestClient(cfg Config, t TestTransport, c TestClock) (*Client, error) {
	return newClient(cfg, hooks{transport: t, clock: c, getenv: func(string) string { return "" }})
}

// NewTestClientWithEnv builds a client that reads environment variables from env.
func NewTestClientWithEnv(cfg Config, t TestTransport, c TestClock, env map[string]string) (*Client, error) {
	return newClient(cfg, hooks{transport: t, clock: c, getenv: func(k string) string { return env[k] }})
}

// AllForTest walks every item from this page on.
func (p *Page[T]) AllForTest(ctx context.Context) ([]any, error) {
	var out []any
	for item, err := range p.All(ctx) {
		if err != nil {
			return out, err
		}
		out = append(out, item)
	}
	return out, nil
}
