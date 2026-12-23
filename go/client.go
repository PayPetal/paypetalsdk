package paypetal

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"runtime"
	"strings"
	"time"
)

// Environment selects the PayPetal API. It is required.
type Environment string

const (
	// Sandbox is the test environment, https://sandbox.paypetalhq.xyz. No real money moves.
	Sandbox Environment = "sandbox"
	// Production is the live environment, https://connect.paypetal.co.
	Production Environment = "production"
)

func (e Environment) baseURL() string {
	switch e {
	case Sandbox:
		return "https://sandbox.paypetalhq.xyz"
	case Production:
		return "https://connect.paypetal.co"
	}
	return ""
}

const (
	defaultTimeout       = 30 * time.Second
	defaultMaxRetries    = 2
	defaultMaxRetryAfter = 60 * time.Second
)

// Config configures a Client. Environment is required; everything else is optional.
type Config struct {
	// Environment is Sandbox or Production. If empty, PAYPETAL_ENVIRONMENT is used.
	Environment Environment
	// AppID and SecretKey are your API credentials. If empty, PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY
	// are used. Keep the secret key on your server.
	AppID     string
	SecretKey string
	// BaseURL overrides the environment's URL. It must be https (http only for localhost).
	BaseURL string
	// Timeout is the limit for each HTTP attempt. Default 30s. The context passed to each call can
	// end it sooner.
	Timeout time.Duration
	// MaxRetries is how many times a retryable failure is retried. Nil means 2; use Int(0) to disable.
	MaxRetries *int
	// MaxRetryAfter is the longest Retry-After the SDK will wait on a 429. Zero means 60s.
	MaxRetryAfter time.Duration
	// HTTPClient sends requests. Its Timeout is ignored (use Timeout) and redirects are never followed.
	HTTPClient *http.Client
	// TokenStore shares the access token between processes. Default: in memory, per client.
	TokenStore TokenStore
	// Logger receives debug logs of requests and retries (never secrets or tokens), and warnings when
	// the token store fails. Default: no logging.
	Logger *slog.Logger
	// UserAgentSuffix is appended to the User-Agent header. Printable ASCII only.
	UserAgentSuffix string
}

// Client is the PayPetal API client. It is safe for concurrent use; create one and reuse it.
type Client struct {
	Customers      *CustomerService
	Payments       *PaymentService
	Collections    *CollectionService
	Transactions   *TransactionService
	Banks          *BankService
	SubWallets     *SubWalletService
	PayoutAccounts *PayoutAccountService
	Payouts        *PayoutService
	TrustCore      *TrustCoreService
	TrustVault     *TrustVaultService

	environment   Environment
	baseURL       string
	appID         string
	tokenStoreKey string
}

// hooks are test seams; nil fields use the real implementations.
type hooks struct {
	transport transport
	clock     clock
	getenv    func(string) string
}

// NewClient validates cfg and returns a client. It makes no network calls: the first API call logs in.
// An invalid configuration returns an *Error of KindValidation with Code "invalid_configuration".
func NewClient(cfg Config) (*Client, error) {
	return newClient(cfg, hooks{})
}

func configError(message, param string) *Error {
	return validationError(param, message, "", "invalid_configuration")
}

func newClient(cfg Config, h hooks) (*Client, error) {
	getenv := h.getenv
	if getenv == nil {
		getenv = os.Getenv
	}
	env := func(name string) string { return strings.TrimSpace(getenv(name)) }
	e := cfg.Environment
	if e == "" {
		e = Environment(env("PAYPETAL_ENVIRONMENT"))
	}
	if e.baseURL() == "" {
		return nil, configError("environment is required: set Config.Environment to paypetal.Sandbox or "+
			"paypetal.Production (or set PAYPETAL_ENVIRONMENT to sandbox or production).", "environment")
	}
	base := cfg.BaseURL
	if base == "" {
		base = e.baseURL()
	}
	base, err := checkBaseURL(base)
	if err != nil {
		return nil, err
	}
	appID := cfg.AppID
	if appID == "" {
		appID = env("PAYPETAL_APP_ID")
	}
	secretKey := cfg.SecretKey
	if secretKey == "" {
		secretKey = env("PAYPETAL_SECRET_KEY")
	}
	timeout := cfg.Timeout
	if timeout < 0 {
		return nil, configError("Timeout must be positive.", "timeout")
	}
	if timeout == 0 {
		timeout = defaultTimeout
	}
	maxRetries := defaultMaxRetries
	if cfg.MaxRetries != nil {
		maxRetries = *cfg.MaxRetries
	}
	if maxRetries < 0 || maxRetries > 10 {
		return nil, configError("MaxRetries must be from 0 to 10.", "maxRetries")
	}
	maxRetryAfter := cfg.MaxRetryAfter
	if maxRetryAfter < 0 {
		return nil, configError("MaxRetryAfter must not be negative.", "maxRetryAfter")
	}
	if maxRetryAfter == 0 {
		maxRetryAfter = defaultMaxRetryAfter
	}
	for _, r := range cfg.UserAgentSuffix {
		if r < 0x20 || r > 0x7e {
			return nil, configError("UserAgentSuffix must be printable ASCII.", "userAgentSuffix")
		}
	}
	ua := "paypetal-go/" + Version + " " + runtime.Version()
	if cfg.UserAgentSuffix != "" {
		ua += " " + cfg.UserAgentSuffix
	}

	c := &Client{environment: e, baseURL: base, appID: appID,
		tokenStoreKey: tokenStoreKey(string(e), base, appID)}

	// The secret lives only in these closures, so no formatting or reflection-free printing of the
	// Client can reach it.
	secrets := func() []string {
		if secretKey == "" {
			return nil
		}
		out := []string{secretKey}
		if appID != "" {
			out = append(out, loginPayload(appID, secretKey))
		}
		return out
	}
	t := h.transport
	if t == nil {
		t = newHTTPTransport(cfg.HTTPClient)
	}
	clk := h.clock
	if clk == nil {
		clk = systemClock{}
	}
	ec := &engineConfig{baseURL: base, timeout: timeout, maxRetries: maxRetries, maxRetryAfter: maxRetryAfter,
		userAgent: ua, clock: clk, logger: cfg.Logger, secrets: secrets}
	loginRequester := &requester{cfg: ec, transport: t}
	store := cfg.TokenStore
	if store == nil {
		store = NewMemoryTokenStore()
	}
	tokens := &tokenManager{store: store, key: c.tokenStoreKey, clock: clk, lock: make(chan struct{}, 1),
		warn: func(ctx context.Context, msg string) {
			if cfg.Logger != nil {
				cfg.Logger.WarnContext(ctx, "paypetal: "+msg)
			}
		},
		login: func(ctx context.Context, reference string) (loginResult, error) {
			if appID == "" || secretKey == "" {
				return loginResult{}, &Error{Kind: KindAuthentication, Code: "missing_credentials",
					Reference: reference, Message: "Missing credentials: set Config.AppID and Config.SecretKey, " +
						"or PAYPETAL_APP_ID and PAYPETAL_SECRET_KEY."}
			}
			res, err := loginRequester.request(ctx, &requestSpec{method: "POST", path: loginPath,
				policy: policyRead, noAuth: true, reference: reference,
				body: map[string]any{"base64Hashed": loginPayload(appID, secretKey)}})
			if err != nil {
				return loginResult{}, err
			}
			data, _ := res.data.(map[string]any)
			token, _ := data["accessToken"].(string)
			if token == "" {
				return loginResult{}, &Error{Kind: KindAuthentication, HTTPStatus: res.status,
					Code: "invalid_login_response", Reference: reference,
					Message: "Login succeeded but no access token was returned."}
			}
			return loginResult{accessToken: token, expireAt: data["expireAt"]}, nil
		}}
	s := service{r: &requester{cfg: ec, transport: t, tokens: tokens}}
	c.Customers = &CustomerService{s}
	c.Payments = &PaymentService{s}
	c.Collections = &CollectionService{s}
	c.Transactions = &TransactionService{s}
	c.Banks = &BankService{s}
	c.SubWallets = &SubWalletService{s}
	c.PayoutAccounts = &PayoutAccountService{s}
	c.Payouts = &PayoutService{s}
	c.TrustCore = &TrustCoreService{s}
	c.TrustVault = &TrustVaultService{s}
	return c, nil
}

var localHosts = map[string]bool{"localhost": true, "127.0.0.1": true, "::1": true}

func checkBaseURL(raw string) (string, error) {
	s := strings.TrimRight(raw, "/")
	u, err := url.Parse(s)
	if err != nil || u.Scheme == "" || u.Host == "" || u.Opaque != "" {
		return "", configError("BaseURL must be an absolute URL.", "baseUrl")
	}
	scheme := strings.ToLower(u.Scheme)
	local := localHosts[strings.ToLower(u.Hostname())]
	if scheme != "https" && !(scheme == "http" && local) {
		return "", configError("BaseURL must use https (http is allowed only for localhost).", "baseUrl")
	}
	if u.User != nil || u.RawQuery != "" || u.ForceQuery || u.Fragment != "" || strings.Contains(s, "#") {
		return "", configError("BaseURL must not contain credentials, a query string or a fragment.", "baseUrl")
	}
	return s, nil
}

func loginPayload(appID, secretKey string) string {
	return base64.StdEncoding.EncodeToString([]byte(secretKey + ":" + appID))
}

func tokenStoreKey(environment, baseURL, appID string) string {
	h := sha256.Sum256([]byte(baseURL))
	return "paypetal:token:v1:" + environment + ":" + hex.EncodeToString(h[:6]) + ":" + appID
}

// Environment returns the client's environment.
func (c *Client) Environment() Environment { return c.environment }

// BaseURL returns the API base URL, without a trailing slash.
func (c *Client) BaseURL() string { return c.baseURL }

// AppID returns the app id.
func (c *Client) AppID() string { return c.appID }

// TokenStoreKey returns the key the access token is stored under.
func (c *Client) TokenStoreKey() string { return c.tokenStoreKey }

// String never includes the secret key or tokens.
func (c *Client) String() string {
	return "paypetal.Client(environment=" + string(c.environment) + ", appId=" + c.appID + ")"
}

// GoString never includes the secret key or tokens.
func (c *Client) GoString() string { return c.String() }

// Format makes every fmt verb (%v, %+v, %#v, %s, ...) print String.
func (c *Client) Format(f fmt.State, _ rune) { _, _ = f.Write([]byte(c.String())) }

// MarshalJSON never includes the secret key or tokens.
func (c *Client) MarshalJSON() ([]byte, error) {
	return json.Marshal(map[string]string{"environment": string(c.environment), "appId": c.appID,
		"baseUrl": c.baseURL})
}
