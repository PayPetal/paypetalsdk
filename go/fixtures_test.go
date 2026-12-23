package paypetal_test

import (
	"bytes"
	"context"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"math/big"
	"net/url"
	"os"
	"path/filepath"
	"reflect"
	"regexp"
	"sort"
	"strings"
	"sync"
	"testing"
	"time"
	"unicode"

	paypetal "github.com/PayPetal/paypetal-go"
	"github.com/PayPetal/paypetal-go/webhook"
)

// Runs every shared fixture in testdata/fixtures (synced from spec/fixtures). See the fixtures README.

var (
	baseURLs  = map[string]string{"sandbox": "https://sandbox.paypetalhq.xyz", "production": "https://connect.paypetal.co"}
	refRe     = regexp.MustCompile(`^pp_sdk_[0-9a-f]{32}$`)
	sixDigits = regexp.MustCompile(`^\d{6}$`)
	codeCall  = regexp.MustCompile(`(?i)authorize|release`)
)

type obj = map[string]any

func TestFixtures(t *testing.T) {
	for _, k := range []string{"PAYPETAL_ENVIRONMENT", "PAYPETAL_APP_ID", "PAYPETAL_SECRET_KEY"} {
		t.Setenv(k, "")
	}
	var files []string
	err := filepath.WalkDir("testdata/fixtures", func(p string, d os.DirEntry, err error) error {
		if err == nil && !d.IsDir() && strings.HasSuffix(p, ".json") {
			files = append(files, p)
		}
		return err
	})
	if err != nil {
		t.Fatal(err)
	}
	sort.Strings(files)
	if len(files) < 100 {
		t.Fatalf("only %d fixtures found", len(files))
	}
	for _, f := range files {
		raw, err := os.ReadFile(f)
		if err != nil {
			t.Fatal(err)
		}
		fx := loadJSON(t, raw).(obj)
		name, _ := fx["name"].(string)
		t.Run(name, func(t *testing.T) {
			var failures []string
			if fx["kind"] == "webhook" {
				failures = runWebhookFixture(fx)
			} else {
				failures = runAPIFixture(fx)
			}
			for _, msg := range failures {
				t.Error(msg)
			}
		})
	}
}

func loadJSON(t *testing.T, b []byte) any {
	d := json.NewDecoder(bytes.NewReader(b))
	d.UseNumber()
	var v any
	if err := d.Decode(&v); err != nil {
		t.Fatal(err)
	}
	return v
}

// ------------------------------------------------------------------ context and matching

type fxCtx struct {
	mu       sync.Mutex
	captures map[string]any
	failures []string
}

func (c *fxCtx) fail(format string, a ...any) {
	c.mu.Lock()
	c.failures = append(c.failures, fmt.Sprintf(format, a...))
	c.mu.Unlock()
}

// plain converts SDK values into maps, slices, strings, numbers and booleans. A model becomes its Raw
// map with every modelled key replaced by the typed field's value, so the typed decoding is checked.
func plain(v any) any {
	if v == nil {
		return nil
	}
	rv := reflect.ValueOf(v)
	switch rv.Kind() {
	case reflect.Pointer:
		if rv.IsNil() {
			return nil
		}
		if rv.Elem().Kind() == reflect.Struct {
			if strings.HasPrefix(rv.Elem().Type().Name(), "Page[") {
				return plainPage(rv)
			}
			return plainStruct(rv.Elem())
		}
		return plain(rv.Elem().Interface())
	case reflect.Struct:
		return plainStruct(rv)
	case reflect.Slice:
		if rv.IsNil() && rv.Type().Elem().Kind() != reflect.Interface {
			return []any{}
		}
		out := make([]any, rv.Len())
		for i := range out {
			out[i] = plain(rv.Index(i).Interface())
		}
		return out
	case reflect.Int, reflect.Int64, reflect.Int32:
		return rv.Int()
	}
	return v
}

func plainPage(rv reflect.Value) any {
	e := rv.Elem()
	has := rv.MethodByName("HasNextPage").Call(nil)[0].Bool()
	return obj{"data": plain(e.FieldByName("Data").Interface()), "page": e.FieldByName("Page").Int(),
		"size": e.FieldByName("Size").Int(), "totalPages": e.FieldByName("TotalPages").Int(),
		"totalElements": e.FieldByName("TotalElements").Int(), "hasNextPage": has}
}

func plainStruct(s reflect.Value) any {
	var raw map[string]any
	typed := map[string]any{}
	collect(s, &raw, typed)
	out := map[string]any{}
	for k, v := range raw {
		out[k] = v
	}
	for k, v := range typed {
		if rv, ok := raw[k]; ok && rv != nil {
			if v == nil {
				continue // e.g. TrustCore initiator sent as an id string
			}
			out[k] = v
		}
	}
	return out
}

func collect(s reflect.Value, raw *map[string]any, typed map[string]any) {
	t := s.Type()
	for i := 0; i < t.NumField(); i++ {
		f := t.Field(i)
		if f.Anonymous && f.Type.Kind() == reflect.Struct {
			collect(s.Field(i), raw, typed)
			continue
		}
		if !f.IsExported() {
			continue
		}
		if f.Name == "Raw" {
			if m, ok := s.Field(i).Interface().(map[string]any); ok && m != nil {
				*raw = m
			}
			continue
		}
		name := strings.Split(f.Tag.Get("json"), ",")[0]
		if name == "" || name == "-" {
			continue
		}
		typed[name] = plain(s.Field(i).Interface())
	}
}

func rat(v any) (*big.Rat, bool) {
	switch x := v.(type) {
	case json.Number:
		return new(big.Rat).SetString(string(x))
	case int64:
		return new(big.Rat).SetInt64(x), true
	case int:
		return new(big.Rat).SetInt64(int64(x)), true
	}
	return nil, false
}

func match(expected, actual any, path string, c *fxCtx, exact bool) {
	actual = plain(actual)
	if e, ok := expected.(string); ok && strings.HasPrefix(e, "$") {
		switch {
		case e == "$any":
			if actual == nil {
				c.fail("%s: expected a value", path)
			}
			return
		case e == "$absent":
			if actual != nil {
				c.fail("%s: expected absent, got %v", path, actual)
			}
			return
		case e == "$ref":
			if s, ok := actual.(string); !ok || !refRe.MatchString(s) {
				c.fail("%s: expected generated reference, got %v", path, actual)
			}
			return
		case strings.HasPrefix(e, "$capture:"):
			c.mu.Lock()
			c.captures[e[9:]] = actual
			c.mu.Unlock()
			return
		case strings.HasPrefix(e, "$same:"):
			c.mu.Lock()
			want := c.captures[e[6:]]
			c.mu.Unlock()
			if want == nil || !reflect.DeepEqual(want, actual) {
				c.fail("%s: expected %v (%s), got %v", path, want, e, actual)
			}
			return
		}
	}
	if m, ok := expected.(obj); ok {
		if want, ok := m["$decimal"]; ok {
			var got *big.Rat
			switch a := actual.(type) {
			case string:
				got, ok = new(big.Rat).SetString(a)
			case int64:
				got, ok = new(big.Rat).SetInt64(a), true
			default:
				ok = false
			}
			w, _ := new(big.Rat).SetString(fmt.Sprint(want))
			if !ok || got.Cmp(w) != 0 {
				c.fail("%s: expected decimal %v, got %#v", path, want, actual)
			}
			return
		}
	}
	switch e := expected.(type) {
	case []any:
		a, ok := actual.([]any)
		if !ok {
			c.fail("%s: expected list, got %#v", path, actual)
			return
		}
		if len(e) != len(a) {
			c.fail("%s: expected %d items, got %d", path, len(e), len(a))
			return
		}
		for i := range e {
			match(e[i], a[i], fmt.Sprintf("%s[%d]", path, i), c, exact)
		}
		return
	case obj:
		a, ok := toObj(actual)
		if !ok {
			c.fail("%s: expected object, got %#v", path, actual)
			return
		}
		for k, v := range e {
			if v == "$absent" {
				if a[k] != nil {
					c.fail("%s.%s: expected absent", path, k)
				}
				continue
			}
			got, present := a[k]
			if !present {
				c.fail("%s.%s: missing", path, k)
				continue
			}
			match(v, got, path+"."+k, c, exact)
		}
		if exact {
			for k := range a {
				if _, ok := e[k]; !ok {
					c.fail("%s.%s: unexpected key", path, k)
				}
			}
		}
		return
	}
	if er, ok := rat(expected); ok {
		if ar, ok := rat(actual); ok {
			if er.Cmp(ar) != 0 {
				c.fail("%s: expected %v, got %v", path, expected, actual)
			}
			return
		}
		c.fail("%s: expected number %v, got %#v", path, expected, actual)
		return
	}
	if !reflect.DeepEqual(expected, actual) {
		c.fail("%s: expected %#v, got %#v", path, expected, actual)
	}
}

func toObj(v any) (map[string]any, bool) {
	switch m := v.(type) {
	case map[string]any:
		return m, true
	case map[string]string:
		out := map[string]any{}
		for k, x := range m {
			out[k] = x
		}
		return out, true
	}
	return nil, false
}

// ------------------------------------------------------------------ fake clock

type fakeClock struct {
	mu     sync.Mutex
	now    time.Time
	sleeps []int64
}

func (f *fakeClock) Now() time.Time {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.now
}

func (f *fakeClock) Sleep(ctx context.Context, d time.Duration) error {
	f.mu.Lock()
	f.sleeps = append(f.sleeps, d.Milliseconds())
	f.now = f.now.Add(d)
	f.mu.Unlock()
	return ctx.Err()
}

func (f *fakeClock) Random() float64 { return 0.5 }

func (f *fakeClock) takeSleeps() []int64 {
	f.mu.Lock()
	defer f.mu.Unlock()
	out := f.sleeps
	f.sleeps = nil
	return out
}

// ------------------------------------------------------------------ mock transport

type mockTransport struct {
	c         *fxCtx
	baseURL   string
	mu        sync.Mutex
	exchanges []obj
	used      []bool
	urls      []string
	tokens    map[string]bool
	release   chan struct{}
}

func (m *mockTransport) load(list any) {
	m.mu.Lock()
	defer m.mu.Unlock()
	m.exchanges, m.used, m.urls = nil, nil, nil
	items, _ := list.([]any)
	for _, x := range items {
		e := x.(obj)
		m.exchanges = append(m.exchanges, e)
		m.used = append(m.used, false)
		resp, _ := e["response"].(obj)
		body, _ := resp["body"].(obj)
		data, _ := body["responseData"].(obj)
		if tok, ok := data["accessToken"].(string); ok {
			m.tokens[tok] = true
		}
	}
}

func (m *mockTransport) send(ctx context.Context, method, rawURL string, headers map[string]string,
	body []byte) paypetal.TestResponse {
	m.mu.Lock()
	m.urls = append(m.urls, rawURL)
	m.mu.Unlock()
	if !strings.HasPrefix(rawURL, m.baseURL+"/") {
		m.c.fail("request to unexpected host: %s", rawURL)
	}
	rest := rawURL[min(len(rawURL), len(m.baseURL)):]
	path, query, _ := strings.Cut(rest, "?")
	var ex obj
	m.mu.Lock()
	for i, e := range m.exchanges {
		req := e["request"].(obj)
		if !m.used[i] && req["method"] == method && req["path"] == path {
			m.used[i] = true
			ex = e
			break
		}
	}
	release := m.release
	m.mu.Unlock()
	if ex == nil {
		m.c.fail("unexpected request %s %s?%s", method, path, query)
		return paypetal.TestResponse{Failure: paypetal.TestNotSent}
	}
	r := ex["request"].(obj)
	label := method + " " + path
	if want, ok := r["query"]; ok {
		got := obj{}
		if query != "" {
			for _, part := range strings.Split(query, "&") {
				k, v, _ := strings.Cut(part, "=")
				dk, err1 := url.QueryUnescape(k)
				dv, err2 := url.QueryUnescape(v)
				if err1 != nil || err2 != nil {
					m.c.fail("%s: bad query encoding %q", label, part)
				}
				got[dk] = dv
			}
		}
		match(want, got, label+" query", m.c, true)
	}
	if hs, ok := r["headers"].(obj); ok {
		for k, v := range hs {
			var got any
			if h, ok := headers[strings.ToLower(k)]; ok {
				got = h
			}
			match(v, got, label+" header "+k, m.c, false)
		}
	}
	if absent, ok := r["headersAbsent"].([]any); ok {
		for _, h := range absent {
			if _, ok := headers[strings.ToLower(h.(string))]; ok {
				m.c.fail("%s: header %v must be absent", label, h)
			}
		}
	}
	_, hasBody := r["body"]
	_, hasContains := r["bodyContains"]
	if hasBody || hasContains {
		var parsed any
		if body != nil {
			d := json.NewDecoder(bytes.NewReader(body))
			d.UseNumber()
			if err := d.Decode(&parsed); err != nil {
				m.c.fail("%s: body is not JSON", label)
			}
		}
		if hasBody {
			match(r["body"], parsed, label+" body", m.c, true)
		}
		if hasContains {
			match(r["bodyContains"], parsed, label+" body", m.c, false)
		}
	}
	resp := ex["response"].(obj)
	if resp["awaitConcurrent"] == true && release != nil {
		select {
		case <-release:
		case <-time.After(2 * time.Second):
		}
	}
	switch resp["network"] {
	case "timeout":
		return paypetal.TestResponse{Failure: paypetal.TestTimeout}
	case "reset":
		return paypetal.TestResponse{Failure: paypetal.TestReset}
	case "not_sent":
		return paypetal.TestResponse{Failure: paypetal.TestNotSent}
	}
	var text []byte
	if rb, ok := resp["rawBody"].(string); ok {
		text = []byte(rb)
	} else {
		b, err := json.Marshal(resp["body"]) // json.Number is written verbatim
		if err != nil {
			m.c.fail("%s: cannot encode mock body: %v", label, err)
		}
		text = b
	}
	rh := map[string]string{}
	if given, ok := resp["headers"].(obj); ok {
		for k, v := range given {
			rh[strings.ToLower(k)] = fmt.Sprint(v)
		}
	}
	status, _ := resp["status"].(json.Number).Int64()
	return paypetal.TestResponse{Status: int(status), Headers: rh, Body: text}
}

func (m *mockTransport) assertAllUsed(where string) {
	m.mu.Lock()
	defer m.mu.Unlock()
	for i, e := range m.exchanges {
		if !m.used[i] {
			req := e["request"].(obj)
			m.c.fail("%s: expected request %v %v was not made", where, req["method"], req["path"])
		}
	}
}

// ------------------------------------------------------------------ invocation

type staticRejection struct{ msg string }

func (s staticRejection) Error() string { return s.msg }

type outcome struct {
	result   any
	response obj
	err      *paypetal.Error
	rejected error
	other    error
}

func exportName(key string) string {
	r := []rune(key)
	r[0] = unicode.ToUpper(r[0])
	s := string(r)
	for _, suffix := range []string{"Id", "Url"} {
		if strings.HasSuffix(s, suffix) {
			s = strings.TrimSuffix(s, suffix) + strings.ToUpper(suffix)
		}
	}
	return s
}

// setField assigns a fixture value to a params field, or reports that Go's types cannot express it.
func setField(f reflect.Value, key string, value any) error {
	switch f.Kind() {
	case reflect.String:
		s, ok := value.(string)
		if !ok {
			return staticRejection{fmt.Sprintf("%s is a string field; got %#v", key, value)}
		}
		f.SetString(s)
		return nil
	case reflect.Map:
		m, ok := value.(obj)
		if !ok {
			return staticRejection{fmt.Sprintf("%s is a map field; got %#v", key, value)}
		}
		f.Set(reflect.ValueOf(toSDKValue(m)))
		return nil
	case reflect.Pointer:
		if value == nil {
			return nil
		}
		p := reflect.New(f.Type().Elem())
		if err := setField(p.Elem(), key, value); err != nil {
			return err
		}
		f.Set(p)
		return nil
	case reflect.Int:
		n, ok := value.(json.Number)
		if !ok {
			return staticRejection{fmt.Sprintf("%s is an int field; got %#v", key, value)}
		}
		i, err := n.Int64()
		if err != nil {
			return staticRejection{fmt.Sprintf("%s is an int field; got %v", key, n)}
		}
		f.SetInt(i)
		return nil
	}
	return fmt.Errorf("runner cannot set %s (%s)", key, f.Type())
}

// toSDKValue turns fixture metadata (json.Number) into values the SDK accepts.
func toSDKValue(v any) any {
	switch x := v.(type) {
	case obj:
		out := map[string]any{}
		for k, e := range x {
			out[k] = toSDKValue(e)
		}
		return out
	case []any:
		out := make([]any, len(x))
		for i, e := range x {
			out[i] = toSDKValue(e)
		}
		return out
	}
	return v
}

func buildParams(t reflect.Type, args obj) (reflect.Value, error) {
	if t.Kind() != reflect.Pointer || t.Elem().Kind() != reflect.Struct {
		return reflect.Value{}, staticRejection{"argument is an object but the parameter is " + t.String()}
	}
	p := reflect.New(t.Elem())
	s := p.Elem()
	for key, value := range args {
		if key == "milestone" {
			m := value.(obj)
			if mt, ok := m["milestoneType"]; ok {
				f := s.FieldByName("MilestoneType")
				if !f.IsValid() {
					return reflect.Value{}, staticRejection{"no MilestoneType"}
				}
				if err := setField(f, "milestoneType", mt); err != nil {
					return reflect.Value{}, err
				}
			}
			if list, ok := m["milestones"].([]any); ok {
				ms := []paypetal.MilestoneParams{}
				for _, item := range list {
					it := item.(obj)
					amount, ok := it["amount"].(string)
					if !ok {
						return reflect.Value{}, staticRejection{"milestone amount must be a string"}
					}
					mp := paypetal.MilestoneParams{Amount: amount}
					if d, ok := it["description"].(string); ok {
						mp.Description = paypetal.String(d)
					}
					ms = append(ms, mp)
				}
				s.FieldByName("Milestones").Set(reflect.ValueOf(ms))
			}
			continue
		}
		f := s.FieldByName(exportName(key))
		if !f.IsValid() {
			return reflect.Value{}, staticRejection{fmt.Sprintf("%s has no field for %q", t.Elem().Name(), key)}
		}
		if err := setField(f, key, value); err != nil {
			return reflect.Value{}, err
		}
	}
	return p, nil
}

func invoke(ctx context.Context, client *paypetal.Client, step obj) (out outcome) {
	defer func() {
		if r := recover(); r != nil {
			out.other = fmt.Errorf("panic: %v", r)
		}
	}()
	resource, method, _ := strings.Cut(step["call"].(string), ".")
	svc := reflect.ValueOf(client).Elem().FieldByName(exportName(resource))
	if !svc.IsValid() {
		out.other = fmt.Errorf("no service %s", resource)
		return
	}
	fn := svc.MethodByName(exportName(method))
	if !fn.IsValid() {
		out.other = fmt.Errorf("no method %s.%s", resource, method)
		return
	}
	ft := fn.Type()
	args, _ := step["args"].([]any)
	nFixed := ft.NumIn()
	if ft.IsVariadic() {
		nFixed--
	}
	if len(args) > nFixed-1 {
		out.other = fmt.Errorf("%s.%s takes %d args, fixture gives %d", resource, method, nFixed-1, len(args))
		return
	}
	in := []reflect.Value{reflect.ValueOf(ctx)}
	for i := 1; i < nFixed; i++ {
		pt := ft.In(i)
		if i-1 >= len(args) {
			in = append(in, reflect.Zero(pt))
			continue
		}
		switch a := args[i-1].(type) {
		case obj:
			v, err := buildParams(pt, a)
			if err != nil {
				var sr staticRejection
				if errors.As(err, &sr) {
					out.rejected = err
				} else {
					out.other = err
				}
				return
			}
			in = append(in, v)
		case string:
			if pt.Kind() != reflect.String {
				out.rejected = staticRejection{fmt.Sprintf("argument %d is not a string", i)}
				return
			}
			in = append(in, reflect.ValueOf(a))
		case nil:
			in = append(in, reflect.Zero(pt))
		default:
			out.rejected = staticRejection{fmt.Sprintf("argument %d is %#v", i, a)}
			return
		}
	}
	var res paypetal.Response
	withResponse := step["withResponse"] == true
	if withResponse {
		in = append(in, reflect.ValueOf(paypetal.CaptureResponse(&res)))
	}
	results := fn.Call(in)
	if errV := results[len(results)-1]; !errV.IsNil() {
		err := errV.Interface().(error)
		var pe *paypetal.Error
		if errors.As(err, &pe) {
			out.err = pe
		} else {
			out.other = err
		}
		return
	}
	result := results[0].Interface()
	if step["iterate"] == true {
		return iterate(ctx, results[0])
	}
	out.result = result
	if withResponse {
		out.response = obj{"status": int64(res.StatusCode), "headers": res.Headers}
	}
	return
}

func iterate(ctx context.Context, page reflect.Value) (out outcome) {
	r := page.MethodByName("AllForTest").Call([]reflect.Value{reflect.ValueOf(ctx)})
	if !r[1].IsNil() {
		var pe *paypetal.Error
		if errors.As(r[1].Interface().(error), &pe) {
			out.err = pe
		} else {
			out.other = r[1].Interface().(error)
		}
		return
	}
	items, _ := r[0].Interface().([]any)
	if items == nil {
		items = []any{}
	}
	out.result = items
	return
}

var kindClass = map[paypetal.Kind]string{
	paypetal.KindValidation: "ValidationError", paypetal.KindNotFound: "NotFoundError",
	paypetal.KindConflict: "ConflictError", paypetal.KindPayment: "PaymentError",
	paypetal.KindAuthentication: "AuthenticationError", paypetal.KindRateLimit: "RateLimitError",
	paypetal.KindInvalidRequest: "InvalidRequestError", paypetal.KindServer: "ServerError",
	paypetal.KindConnection: "ConnectionError", paypetal.KindSignatureVerification: "SignatureVerificationError",
}

func errorField(e *paypetal.Error, k string) any {
	switch k {
	case "httpStatus":
		if e.HTTPStatus == 0 {
			return nil
		}
		return int64(e.HTTPStatus)
	case "type":
		return nilIfEmpty(e.Type)
	case "code":
		return nilIfEmpty(e.Code)
	case "param":
		return nilIfEmpty(e.Param)
	case "reference":
		return nilIfEmpty(e.Reference)
	case "outcomeUnknown":
		return e.OutcomeUnknown
	case "headers":
		return e.Headers
	case "retryAfter":
		if e.RetryAfter == nil {
			return nil
		}
		return int64(*e.RetryAfter)
	}
	return "<unknown field " + k + ">"
}

func nilIfEmpty(s string) any {
	if s == "" {
		return nil
	}
	return s
}

func checkOutcome(o outcome, expect obj, where string, c *fxCtx) {
	if o.other != nil {
		c.fail("%s: unexpected %v", where, o.other)
		return
	}
	if o.rejected != nil {
		if expect["staticRejectionAllowed"] != true {
			c.fail("%s: the Go API cannot express this call: %v", where, o.rejected)
		}
		return
	}
	if want, ok := expect["error"].(obj); ok {
		if o.err == nil {
			c.fail("%s: expected %v, but the call succeeded with %v", where, want, plain(o.result))
			return
		}
		rest := obj{}
		for k, v := range want {
			rest[k] = v
		}
		if cls, ok := rest["class"]; ok {
			delete(rest, "class")
			if cls != kindClass[o.err.Kind] {
				c.fail("%s: expected %v, got %s: %s", where, cls, kindClass[o.err.Kind], o.err.Message)
			}
		}
		if nc, ok := rest["messageNotContains"].([]any); ok {
			delete(rest, "messageNotContains")
			for _, s := range nc {
				str := s.(string)
				if strings.Contains(o.err.Error(), str) || strings.Contains(fmt.Sprintf("%#v", o.err), str) {
					c.fail("%s: error exposes %s...", where, str[:6])
				}
			}
		}
		actual := obj{}
		for k := range rest {
			actual[k] = errorField(o.err, k)
		}
		match(rest, actual, where+" error", c, false)
		return
	}
	if o.err != nil {
		c.fail("%s: unexpected %s: %s (code %s)", where, kindClass[o.err.Kind], o.err.Message, o.err.Code)
		return
	}
	if want, ok := expect["result"]; ok {
		match(want, o.result, where+" result", c, false)
	}
	if want, ok := expect["response"]; ok {
		match(want, o.response, where+" response", c, false)
	}
}

func num(v any) int64 {
	n, _ := v.(json.Number)
	r, ok := new(big.Rat).SetString(string(n))
	if !ok {
		return 0
	}
	f, _ := r.Float64()
	return int64(f)
}

func checkSleeps(sleeps []int64, expect obj, where string, c *fxCtx) {
	if want, ok := expect["sleepsMs"].([]any); ok {
		w := []int64{}
		for _, x := range want {
			w = append(w, num(x))
		}
		if len(w) != len(sleeps) || (len(w) > 0 && !reflect.DeepEqual(w, sleeps)) {
			c.fail("%s: expected sleeps %v, got %v", where, w, sleeps)
		}
	}
	if n, ok := expect["sleepsCount"]; ok && num(n) != int64(len(sleeps)) {
		c.fail("%s: expected %v sleeps, got %d", where, n, len(sleeps))
	}
	limit := int64(60_000)
	if m, ok := expect["maxSleepMs"]; ok {
		limit = num(m)
	}
	for _, s := range sleeps {
		if s < 0 || s > limit {
			c.fail("%s: sleep %dms outside [0, %d]", where, s, limit)
		}
	}
}

// ------------------------------------------------------------------ fixtures

func clientForms(client *paypetal.Client) []string {
	j, _ := json.Marshal(client)
	return []string{client.String(), fmt.Sprintf("%v", client), fmt.Sprintf("%+v", client),
		fmt.Sprintf("%#v", client), fmt.Sprintf("%v", *client), fmt.Sprintf("%+v", *client), string(j)}
}

func makeClient(config obj, clock *fakeClock, t *mockTransport) (*paypetal.Client, error) {
	cfg := paypetal.Config{}
	if e, ok := config["environment"].(string); ok {
		cfg.Environment = paypetal.Environment(e)
	}
	cfg.AppID, _ = config["appId"].(string)
	cfg.SecretKey, _ = config["secretKey"].(string)
	cfg.BaseURL, _ = config["baseUrl"].(string)
	if v, ok := config["maxRetries"]; ok {
		cfg.MaxRetries = paypetal.Int(int(num(v)))
	}
	if v, ok := config["maxRetryAfter"]; ok {
		r, _ := new(big.Rat).SetString(string(v.(json.Number)))
		f, _ := r.Float64()
		cfg.MaxRetryAfter = time.Duration(f * float64(time.Second))
	}
	if v, ok := config["timeoutMs"]; ok {
		cfg.Timeout = time.Duration(num(v)) * time.Millisecond
	}
	cfg.Logger = slog.New(slog.NewTextHandler(t.logs(), &slog.HandlerOptions{Level: slog.LevelDebug}))
	return paypetal.NewTestClient(cfg, t.send, clock)
}

type syncBuffer struct {
	mu sync.Mutex
	b  bytes.Buffer
}

func (s *syncBuffer) Write(p []byte) (int, error) {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.b.Write(p)
}

func (s *syncBuffer) String() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.b.String()
}

var logBuffers sync.Map

func (m *mockTransport) logs() *syncBuffer {
	b, _ := logBuffers.LoadOrStore(m, &syncBuffer{})
	return b.(*syncBuffer)
}

func runAPIFixture(fx obj) []string {
	c := &fxCtx{captures: map[string]any{}}
	config, _ := fx["config"].(obj)
	if config == nil {
		config = obj{}
	}
	env, _ := config["environment"].(string)
	base, ok := config["baseUrl"].(string)
	if !ok {
		base = baseURLs[env]
		if base == "" {
			base = "https://invalid.example"
		}
	}
	nowISO, ok := config["now"].(string)
	if !ok {
		nowISO = "2027-01-01T00:00:00Z"
	}
	start, err := time.Parse(time.RFC3339Nano, nowISO)
	if err != nil {
		return []string{"bad now: " + nowISO}
	}
	clock := &fakeClock{now: start}
	tr := &mockTransport{c: c, baseURL: base, tokens: map[string]bool{}}
	ctx := context.Background()

	var secrets []string
	if sk, ok := config["secretKey"].(string); ok {
		secrets = append(secrets, sk)
		if app, ok := config["appId"].(string); ok {
			secrets = append(secrets, base64.StdEncoding.EncodeToString([]byte(sk+":"+app)))
		}
	}
	var errs []*paypetal.Error
	var client *paypetal.Client
	steps, _ := fx["steps"].([]any)
	for i, raw := range steps {
		s := raw.(obj)
		where := fmt.Sprintf("step %d", i+1)
		expect, _ := s["expect"].(obj)
		if expect == nil {
			expect = obj{}
		}
		if s["construct"] == true {
			_, err := makeClient(config, clock, tr)
			if err == nil {
				c.fail("%s: construction should have failed", where)
				continue
			}
			var pe *paypetal.Error
			if !errors.As(err, &pe) {
				c.fail("%s: construction failed with %T", where, err)
				continue
			}
			errs = append(errs, pe)
			checkOutcome(outcome{err: pe}, expect, where, c)
			continue
		}
		if client == nil {
			client, err = makeClient(config, clock, tr)
			if err != nil {
				c.fail("%s: construction failed: %v", where, err)
				break
			}
		}
		_, hasCall := s["call"]
		_, hasConc := s["concurrent"]
		if adv, ok := s["advanceSeconds"]; ok && !hasCall && !hasConc {
			clock.mu.Lock()
			clock.now = clock.now.Add(time.Duration(num(adv)) * time.Second)
			clock.mu.Unlock()
			continue
		}
		if s["inspectClient"] == true {
			for _, bad := range expect["notContains"].([]any) {
				for _, form := range clientForms(client) {
					if strings.Contains(form, bad.(string)) {
						c.fail("%s: client form exposes a secret", where)
					}
				}
			}
			continue
		}
		tr.load(s["exchanges"])
		clock.takeSleeps()
		if hasConc {
			calls := s["concurrent"].([]any)
			release := make(chan struct{})
			tr.mu.Lock()
			tr.release = release
			tr.mu.Unlock()
			outs := make([]outcome, len(calls))
			var wg sync.WaitGroup
			for j, call := range calls {
				wg.Add(1)
				go func() {
					defer wg.Done()
					outs[j] = invoke(ctx, client, call.(obj))
				}()
			}
			time.Sleep(50 * time.Millisecond)
			close(release)
			wg.Wait()
			for j, call := range calls {
				if outs[j].err != nil {
					errs = append(errs, outs[j].err)
				}
				cexp, _ := call.(obj)["expect"].(obj)
				if cexp == nil {
					cexp = obj{}
				}
				checkOutcome(outs[j], cexp, fmt.Sprintf("%s.%d", where, j+1), c)
			}
		} else {
			call := s["call"].(string)
			args, _ := s["args"].([]any)
			for _, a := range args {
				if str, ok := a.(string); ok && sixDigits.MatchString(str) && codeCall.MatchString(call) {
					secrets = append(secrets, str)
				}
			}
			o := invoke(ctx, client, s)
			if o.err != nil {
				errs = append(errs, o.err)
			}
			tr.mu.Lock()
			sent := len(tr.urls)
			urls := append([]string{}, tr.urls...)
			tr.mu.Unlock()
			if o.rejected != nil && sent > 0 {
				c.fail("%s: a statically rejected call sent a request", where)
			}
			checkOutcome(o, expect, where, c)
			checkSleeps(clock.takeSleeps(), expect, where, c)
			if want, ok := expect["captured"]; ok {
				c.mu.Lock()
				caps := obj{}
				for k, v := range c.captures {
					caps[k] = v
				}
				c.mu.Unlock()
				match(want, caps, where+" captured", c, false)
			}
			if b, ok := expect["baseUrl"].(string); ok {
				for _, u := range urls {
					if !strings.HasPrefix(u, b+"/") {
						c.fail("%s: request went to %s", where, u)
					}
				}
			}
			if o.rejected != nil {
				tr.load(nil)
				continue
			}
		}
		tr.assertAllUsed(where)
	}

	sources := []string{tr.logs().String()}
	for _, e := range errs {
		j, _ := json.Marshal(e)
		sources = append(sources, e.Error(), fmt.Sprintf("%v", e), fmt.Sprintf("%+v", e),
			fmt.Sprintf("%#v", e), fmt.Sprintf("%#v", *e), string(j))
	}
	if client != nil {
		sources = append(sources, clientForms(client)...)
	}
	for tok := range tr.tokens {
		secrets = append(secrets, tok)
	}
	for _, secret := range secrets {
		for _, src := range sources {
			if strings.Contains(src, secret) {
				c.fail("secret leak: %s... found in logs/errors/client", secret[:min(6, len(secret))])
				break
			}
		}
	}
	return c.failures
}

func runWebhookFixture(fx obj) []string {
	c := &fxCtx{captures: map[string]any{}}
	for _, raw := range fx["cases"].([]any) {
		cs := raw.(obj)
		where, _ := cs["name"].(string)
		body := []byte(cs["rawBody"].(string))
		expect := cs["expect"].(obj)
		options, _ := cs["options"].(obj)
		sig, _ := cs["signature"].(string)
		var secrets []string
		for _, s := range cs["secrets"].([]any) {
			str, _ := s.(string)
			secrets = append(secrets, str)
		}
		opts := webhook.Options{}
		if v, ok := options["toleranceSeconds"]; ok {
			opts.Tolerance = time.Duration(num(v)) * time.Second
		}
		if v, ok := options["now"].(string); ok {
			now, err := time.Parse(time.RFC3339Nano, v)
			if err != nil {
				c.fail("%s: bad now", where)
				continue
			}
			opts.Now = func() time.Time { return now }
		}
		if want, ok := expect["verifySignature"]; ok {
			if got := webhook.VerifySignature(body, sig, secrets); got != want {
				c.fail("%s: VerifySignature returned %v", where, got)
			}
		}
		ev, err := webhook.ConstructEventWithOptions(body, sig, secrets, opts)
		if err != nil {
			var pe *paypetal.Error
			if !errors.As(err, &pe) {
				c.fail("%s: error is %T", where, err)
				continue
			}
			if _, ok := expect["error"]; !ok {
				c.fail("%s: unexpected %s", where, pe.Message)
				continue
			}
			checkOutcome(outcome{err: pe}, expect, where, c)
			for _, s := range secrets {
				if s != "" && (strings.Contains(pe.Error(), s) || strings.Contains(fmt.Sprintf("%#v", pe), s)) {
					c.fail("%s: error exposes the secret", where)
				}
			}
			continue
		}
		if want, ok := expect["error"]; ok {
			c.fail("%s: expected %v, got event %s", where, want, ev.Type)
			continue
		}
		if want, ok := expect["type"]; ok && want != ev.Type {
			c.fail("%s: type %s", where, ev.Type)
		}
		if want, ok := expect["eventName"]; ok && (ev.Type != webhook.Unknown || want != ev.EventName) {
			c.fail("%s: eventName %s", where, ev.EventName)
		}
		if want, ok := expect["dedupeKey"]; ok && want != webhook.DedupeKey(ev) {
			c.fail("%s: dedupeKey %s", where, webhook.DedupeKey(ev))
		}
		if want, ok := expect["data"]; ok {
			match(want, ev.Data, where+" data", c, false)
		}
	}
	return c.failures
}
