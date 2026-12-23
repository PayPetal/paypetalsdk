package paypetal

import (
	"context"
	"crypto/subtle"
	"fmt"
	"sync"
	"time"

	"github.com/PayPetal/paypetal-go/internal/jsonx"
)

const (
	renewBefore = time.Hour
	maxLifetime = 7 * 24 * time.Hour
)

// StoredToken is a cached access token. Printing it never shows the token.
type StoredToken struct {
	AccessToken string
	ExpiresAt   time.Time
}

// String hides the token.
func (t StoredToken) String() string {
	return fmt.Sprintf("StoredToken{AccessToken: [REDACTED], ExpiresAt: %s}", t.ExpiresAt.Format(time.RFC3339))
}

// GoString hides the token from %#v.
func (t StoredToken) GoString() string { return t.String() }

// TokenStore is where access tokens are cached. Implementations must be safe for concurrent use.
//
// The default, MemoryTokenStore, caches per client. Use a shared store (LyteCache, a database)
// when many processes or servers share one app id, so they do not each log in. Keys never contain your
// secret key; values are access tokens, so keep the store private.
//
// Store errors never fail a call: a failed Get is a cache miss, and failed Set or Delete calls are
// logged at Warn.
type TokenStore interface {
	// Get returns the cached token for key, or nil.
	Get(ctx context.Context, key string) (*StoredToken, error)
	// Set caches token for ttl, which is always positive.
	Set(ctx context.Context, key string, token StoredToken, ttl time.Duration) error
	// Delete removes the cached token, if any.
	Delete(ctx context.Context, key string) error
}

// MemoryTokenStore is an in-process TokenStore (the default). It is safe for concurrent use.
type MemoryTokenStore struct {
	mu   sync.Mutex
	data map[string]StoredToken
}

// NewMemoryTokenStore returns an empty store.
func NewMemoryTokenStore() *MemoryTokenStore {
	return &MemoryTokenStore{data: map[string]StoredToken{}}
}

// Get implements TokenStore.
func (m *MemoryTokenStore) Get(_ context.Context, key string) (*StoredToken, error) {
	m.mu.Lock()
	defer m.mu.Unlock()
	if t, ok := m.data[key]; ok {
		return &t, nil
	}
	return nil, nil
}

// Set implements TokenStore.
func (m *MemoryTokenStore) Set(_ context.Context, key string, token StoredToken, _ time.Duration) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.data[key] = token
	return nil
}

// Delete implements TokenStore.
func (m *MemoryTokenStore) Delete(_ context.Context, key string) error {
	m.mu.Lock()
	defer m.mu.Unlock()
	delete(m.data, key)
	return nil
}

// String does not show tokens.
func (m *MemoryTokenStore) String() string { return "MemoryTokenStore" }

// GoString does not show tokens.
func (m *MemoryTokenStore) GoString() string { return "MemoryTokenStore" }

type loginResult struct {
	accessToken string
	expireAt    any
}

// tokenManager caches the access token with a single shared login. The lock is a channel so that
// waiting for it respects the caller's context.
type tokenManager struct {
	store TokenStore
	key   string
	clock clock
	login func(ctx context.Context, reference string) (loginResult, error)
	warn  func(ctx context.Context, msg string)
	lock  chan struct{}
	mu    sync.Mutex // guards memo
	memo  *StoredToken
}

func (m *tokenManager) usable(t *StoredToken) bool {
	return t != nil && t.AccessToken != "" && m.clock.Now().Before(t.ExpiresAt.Add(-renewBefore))
}

func (m *tokenManager) cached() *StoredToken {
	m.mu.Lock()
	defer m.mu.Unlock()
	return m.memo
}

func (m *tokenManager) setMemo(t *StoredToken) {
	m.mu.Lock()
	m.memo = t
	m.mu.Unlock()
}

func (m *tokenManager) acquire(ctx context.Context) error {
	if err := ctx.Err(); err != nil {
		return err // select picks randomly when both cases are ready
	}
	select {
	case m.lock <- struct{}{}:
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

func (m *tokenManager) get(ctx context.Context, reference string) (*StoredToken, error) {
	if t := m.cached(); m.usable(t) {
		return t, nil
	}
	if err := m.acquire(ctx); err != nil {
		return nil, err
	}
	defer func() { <-m.lock }()
	if t := m.cached(); m.usable(t) {
		return t, nil
	}
	if t, err := m.store.Get(ctx, m.key); err != nil {
		m.warn(ctx, "token store get failed")
	} else if m.usable(t) {
		m.setMemo(t)
		return t, nil
	}
	started := m.clock.Now()
	r, err := m.login(ctx, reference)
	if err != nil {
		return nil, err
	}
	token := &StoredToken{AccessToken: r.accessToken, ExpiresAt: resolveExpiry(started, r.expireAt)}
	ttl := token.ExpiresAt.Add(-renewBefore).Sub(m.clock.Now()).Truncate(time.Second)
	if ttl > 0 {
		if err := m.store.Set(ctx, m.key, *token, ttl); err != nil {
			m.warn(ctx, "token store set failed")
		}
	}
	m.setMemo(token)
	return token, nil
}

func (m *tokenManager) invalidate(ctx context.Context, failed *StoredToken) {
	if err := m.acquire(ctx); err != nil {
		return
	}
	defer func() { <-m.lock }()
	if t := m.cached(); t != nil && !same(t.AccessToken, failed.AccessToken) {
		return
	}
	m.setMemo(nil)
	t, err := m.store.Get(ctx, m.key)
	if err != nil || t == nil || same(t.AccessToken, failed.AccessToken) {
		if err := m.store.Delete(ctx, m.key); err != nil {
			m.warn(ctx, "token store delete failed")
		}
	}
}

func same(a, b string) bool { return subtle.ConstantTimeCompare([]byte(a), []byte(b)) == 1 }

func resolveExpiry(started time.Time, expireAt any) time.Time {
	t, ok := jsonx.ParseTimestamp(expireAt)
	if !ok {
		// Unreadable expiry: usable for this call, renewed on the next.
		return started.Add(renewBefore + time.Minute)
	}
	if limit := started.Add(maxLifetime); t.After(limit) {
		return limit
	}
	return t
}
