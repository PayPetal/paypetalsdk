package paypetal

import (
	"bytes"
	"context"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptrace"
	"strings"
	"sync/atomic"
	"time"
)

// failureKind says whether a failed request may have reached the server.
type failureKind int

const (
	// notSent: provably never reached the server (DNS, connection refused, TLS handshake).
	notSent failureKind = iota + 1
	// timedOut: no response in time; the server may have processed it.
	timedOut
	// reset: the connection broke; the server may have processed it.
	reset
	// callerDone: the caller's context was cancelled or reached its deadline.
	callerDone
)

type transportResponse struct {
	status  int
	headers map[string]string
	body    []byte
}

// transportFailure carries no message or cause, so nothing can leak through it.
type transportFailure struct {
	kind       failureKind
	mayHaveRun bool // for callerDone: whether the request had been written
}

// transport sends one HTTP request. Implementations must not follow redirects.
type transport interface {
	send(ctx context.Context, method, url string, headers map[string]string, body []byte,
		timeout time.Duration) (*transportResponse, *transportFailure)
}

// maxResponseBytes bounds how much of a response body is read.
const maxResponseBytes = 16 << 20

type httpTransport struct {
	client *http.Client
}

func newHTTPTransport(c *http.Client) *httpTransport {
	if c == nil {
		c = &http.Client{}
	}
	cp := *c
	cp.Timeout = 0 // each attempt has its own deadline
	cp.CheckRedirect = func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }
	return &httpTransport{client: &cp}
}

func (t *httpTransport) send(ctx context.Context, method, url string, headers map[string]string,
	body []byte, timeout time.Duration) (*transportResponse, *transportFailure) {
	attempt, cancel := context.WithTimeout(ctx, timeout)
	defer cancel()
	var wrote atomic.Bool
	attempt = httptrace.WithClientTrace(attempt, &httptrace.ClientTrace{
		WroteHeaders: func() { wrote.Store(true) },
	})
	var rd io.Reader
	if body != nil {
		rd = bytes.NewReader(body)
	}
	req, err := http.NewRequestWithContext(attempt, method, url, rd)
	if err != nil {
		return nil, &transportFailure{kind: notSent}
	}
	for k, v := range headers {
		req.Header.Set(k, v)
	}
	res, err := t.client.Do(req)
	if err != nil {
		return nil, classify(ctx, attempt, err, wrote.Load())
	}
	defer res.Body.Close()
	data, err := io.ReadAll(io.LimitReader(res.Body, maxResponseBytes))
	if err != nil {
		return nil, classify(ctx, attempt, err, true)
	}
	h := make(map[string]string, len(res.Header))
	for k, v := range res.Header {
		h[strings.ToLower(k)] = strings.Join(v, ", ")
	}
	return &transportResponse{status: res.StatusCode, headers: h, body: data}, nil
}

// classify decides whether the request may have reached the server. It never keeps err.
func classify(caller, attempt context.Context, err error, wroteHeaders bool) *transportFailure {
	if caller.Err() != nil {
		return &transportFailure{kind: callerDone, mayHaveRun: wroteHeaders}
	}
	if !wroteHeaders {
		return &transportFailure{kind: notSent}
	}
	var ne net.Error
	if errors.Is(attempt.Err(), context.DeadlineExceeded) || (errors.As(err, &ne) && ne.Timeout()) {
		return &transportFailure{kind: timedOut}
	}
	return &transportFailure{kind: reset}
}
