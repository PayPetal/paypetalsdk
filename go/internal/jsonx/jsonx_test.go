package jsonx

import (
	"errors"
	"strings"
	"testing"
)

func TestPlain(t *testing.T) {
	cases := map[string]string{
		"0": "0", "12.50": "12.50", "-3": "-3", "1e2": "100", "1E+2": "100", "2.5E-1": "0.25",
		"1.23e1": "12.3", "-1.5e-3": "-0.0015", "123456789012345678901234567890.01": "123456789012345678901234567890.01",
		"0.1e1": "1", "5e0": "5", "1e999999": "1e999999", "1e1001": "1e1001",
	}
	for in, want := range cases {
		if got := Plain(in); got != want {
			t.Errorf("Plain(%s) = %s, want %s", in, got, want)
		}
	}
	if got := Plain("1e1000"); len(got) != 1001 {
		t.Errorf("1e1000 expanded to %d chars", len(got))
	}
}

func TestParse(t *testing.T) {
	v, err := Parse([]byte(`{"amount":2500.50,"totalElements":3,"pageNumber":2.0,"nested":{"sequence":1},"list":[1e2,true,null,"s"]}`))
	if err != nil {
		t.Fatal(err)
	}
	m := v.(map[string]any)
	if m["amount"] != "2500.50" || m["totalElements"] != int64(3) || m["pageNumber"] != int64(2) {
		t.Fatalf("%#v", m)
	}
	if m["nested"].(map[string]any)["sequence"] != int64(1) {
		t.Fatalf("%#v", m["nested"])
	}
	list := m["list"].([]any)
	if list[0] != "100" || list[1] != true || list[2] != nil || list[3] != "s" {
		t.Fatalf("%#v", list)
	}
	for _, bad := range []string{`{"a":1} {}`, "{\"a\":\"\xff\"}", `{"a":`, ``, `nul`} {
		if _, err := Parse([]byte(bad)); !errors.Is(err, ErrInvalid) {
			t.Errorf("Parse(%q) = %v", bad, err)
		}
	}
}

func TestNormalizeMetadata(t *testing.T) {
	v, _ := Parse([]byte(`{"metadata":"{\"a\":1}","items":[{"metadata":"not json"}]}`))
	m := NormalizeMetadata(v).(map[string]any)
	if md, ok := m["metadata"].(map[string]any); !ok || md["a"] != "1" {
		t.Fatalf("%#v", m["metadata"])
	}
	if got := m["items"].([]any)[0].(map[string]any)["metadata"]; got != "not json" {
		t.Fatalf("%#v", got)
	}
}

func TestEncode(t *testing.T) {
	b, err := Encode(map[string]any{"amount": "10.00", "html": "<a&b>", "n": 3, "list": []any{true, nil}})
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(string(b), `"html":"<a&b>"`) || !strings.Contains(string(b), `"amount":"10.00"`) {
		t.Fatalf("%s", b)
	}
	if _, err := Encode(map[string]any{"bad": "\xff"}); !errors.Is(err, ErrBadText) {
		t.Fatalf("invalid UTF-8 accepted: %v", err)
	}
	if _, err := Encode(map[string]any{"bad\xff": "x"}); !errors.Is(err, ErrBadText) {
		t.Fatalf("invalid UTF-8 key accepted: %v", err)
	}
	for _, bad := range []any{func() {}, make(chan int), map[int]string{1: "a"}} {
		if _, err := Encode(map[string]any{"v": bad}); !errors.Is(err, ErrUnsupported) {
			t.Fatalf("%T accepted: %v", bad, err)
		}
	}
}

func TestParseTimestamp(t *testing.T) {
	for _, ok := range []string{"2027-01-08T10:00:00Z", "2027-01-08T10:00:00.123+01:00", "2027-01-08 10:00:00.000+0000",
		"2027-01-08T10:00:00.123456789Z"} {
		if _, good := ParseTimestamp(ok); !good {
			t.Errorf("rejected %s", ok)
		}
	}
	for _, bad := range []any{"2027-01-08T10:00:00", "2027-01-08", "yesterday", 1735689600, nil} {
		if _, good := ParseTimestamp(bad); good {
			t.Errorf("accepted %v", bad)
		}
	}
}

type inner struct {
	Name string         `json:"name"`
	Raw  map[string]any `json:"-"`
}

type outer struct {
	Base
	Count int               `json:"count"`
	Kids  []*inner          `json:"kids"`
	Child *inner            `json:"child"`
	Flag  bool              `json:"flag"`
	Meta  map[string]any    `json:"meta"`
	Any   any               `json:"any"`
	Bad   int               `json:"bad"`
	Raw   map[string]any    `json:"-"`
	Skip  string            `json:"-"`
	Tags  map[string]string `json:"tags"`
}

type Base struct {
	ID string `json:"id"`
}

func TestInto(t *testing.T) {
	v, _ := Parse([]byte(`{"id":"x","count":"7","kids":[{"name":"a"},5,{"name":"b"}],"child":{"name":"c","z":1},"flag":true,"meta":{"k":"v"},"any":[1],"bad":"1.5","Skip":"no","tags":{"a":"b"}}`))
	var o outer
	Into(&o, v.(map[string]any))
	if o.ID != "x" || o.Count != 7 || len(o.Kids) != 2 || o.Kids[1].Name != "b" || o.Child.Name != "c" ||
		o.Child.Raw["z"] != "1" || !o.Flag || o.Meta["k"] != "v" || o.Any == nil || o.Bad != 0 || o.Skip != "" ||
		o.Raw["id"] != "x" {
		t.Fatalf("%+v", o)
	}
	Into(nil, nil)
	Into(o, nil) // not a pointer: ignored
}
