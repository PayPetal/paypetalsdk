// Package jsonx is exact JSON for money: numbers keep their exact decimal value as strings, except the
// fields the API defines as integers, which become int64. Nothing ever passes through float64.
package jsonx

import (
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"strings"
	"unicode/utf8"
)

// IntegerKeys are the fields the API defines as integers.
var IntegerKeys = map[string]bool{
	"totalElements": true, "totalPages": true, "pageNumber": true, "pageSize": true,
	"sequence": true, "milestoneSequence": true,
}

// ErrInvalid is returned for any input that is not a single valid JSON value. It carries no input.
var ErrInvalid = errors.New("invalid JSON")

// Parse decodes JSON into map[string]any, []any, string, int64 (integer keys), bool and nil.
// Numbers become plain decimal strings (no exponent). Invalid UTF-8 is rejected.
func Parse(data []byte) (any, error) {
	if !utf8.Valid(data) {
		return nil, ErrInvalid
	}
	dec := json.NewDecoder(bytes.NewReader(data))
	dec.UseNumber()
	var v any
	if err := dec.Decode(&v); err != nil {
		return nil, ErrInvalid
	}
	if _, err := dec.Token(); err != io.EOF {
		return nil, ErrInvalid
	}
	return convert(v, ""), nil
}

func convert(v any, key string) any {
	switch x := v.(type) {
	case map[string]any:
		for k, val := range x {
			x[k] = convert(val, k)
		}
		return x
	case []any:
		for i, val := range x {
			x[i] = convert(val, "")
		}
		return x
	case json.Number:
		s := Plain(string(x))
		if IntegerKeys[key] {
			if n, ok := parseInt(s); ok {
				return n
			}
		}
		return s
	default:
		return v
	}
}

func parseInt(s string) (int64, bool) {
	// Accept integral values such as "2" or "2.0".
	if i := strings.IndexByte(s, '.'); i >= 0 {
		if strings.Trim(s[i+1:], "0") != "" {
			return 0, false
		}
		s = s[:i]
	}
	neg := strings.HasPrefix(s, "-")
	if neg {
		s = s[1:]
	}
	if s == "" || len(s) > 18 {
		return 0, false
	}
	var n int64
	for _, c := range s {
		if c < '0' || c > '9' {
			return 0, false
		}
		n = n*10 + int64(c-'0')
	}
	if neg {
		n = -n
	}
	return n, true
}

// maxExpand is the largest exponent Plain expands.
const maxExpand = 1000

// Plain rewrites a JSON number literal as a plain decimal string without an exponent, exactly.
// "1e2" -> "100", "2.5E-1" -> "0.25", "-0.0" -> "-0.0". Exponents above maxExpand are left as is.
func Plain(num string) string {
	mant, exp := num, 0
	if i := strings.IndexAny(num, "eE"); i >= 0 {
		mant = num[:i]
		e := num[i+1:]
		sign := 1
		if strings.HasPrefix(e, "+") {
			e = e[1:]
		} else if strings.HasPrefix(e, "-") {
			sign, e = -1, e[1:]
		}
		// An absurd exponent keeps its (still exact) literal form rather than expanding into a huge
		// string: one 8-byte "1e999999" would otherwise allocate a megabyte.
		if len(e) > 4 {
			return num
		}
		for _, c := range e {
			exp = exp*10 + int(c-'0')
		}
		if exp > maxExpand {
			return num
		}
		exp *= sign
	} else {
		return num
	}
	neg := strings.HasPrefix(mant, "-")
	if neg {
		mant = mant[1:]
	}
	intPart, frac := mant, ""
	if i := strings.IndexByte(mant, '.'); i >= 0 {
		intPart, frac = mant[:i], mant[i+1:]
	}
	digits := intPart + frac
	point := len(intPart) + exp
	var out string
	switch {
	case point <= 0:
		out = "0." + strings.Repeat("0", -point) + digits
	case point >= len(digits):
		out = digits + strings.Repeat("0", point-len(digits))
	default:
		out = digits[:point] + "." + digits[point:]
	}
	// Trim leading zeros of the integer part.
	if i := strings.IndexByte(out, '.'); i > 1 || (i < 0 && len(out) > 1) {
		end := i
		if end < 0 {
			end = len(out)
		}
		trimmed := strings.TrimLeft(out[:end], "0")
		if trimmed == "" {
			trimmed = "0"
		}
		out = trimmed + out[end:]
	}
	if neg {
		out = "-" + out
	}
	return out
}

// NormalizeMetadata turns "metadata" sent as a JSON-encoded string into an object, recursively.
func NormalizeMetadata(v any) any {
	switch x := v.(type) {
	case []any:
		for i, val := range x {
			x[i] = NormalizeMetadata(val)
		}
		return x
	case map[string]any:
		for k, val := range x {
			if s, ok := val.(string); k == "metadata" && ok && strings.HasPrefix(strings.TrimSpace(s), "{") {
				if parsed, err := Parse([]byte(s)); err == nil {
					if m, ok := parsed.(map[string]any); ok {
						x[k] = m
						continue
					}
				}
				continue
			}
			x[k] = NormalizeMetadata(val)
		}
		return x
	default:
		return v
	}
}

// ErrBadText means a string is not valid UTF-8. ErrUnsupported means a value has no JSON form.
var (
	ErrBadText     = errors.New("text is not valid UTF-8")
	ErrUnsupported = errors.New("value cannot be encoded as JSON")
)

// Encode serialises a request body. It never escapes HTML characters and rejects invalid UTF-8
// (encoding/json would silently replace it).
func Encode(v any) ([]byte, error) {
	if err := check(v); err != nil {
		return nil, err
	}
	var buf bytes.Buffer
	enc := json.NewEncoder(&buf)
	enc.SetEscapeHTML(false)
	if err := enc.Encode(v); err != nil {
		return nil, ErrUnsupported
	}
	return bytes.TrimRight(buf.Bytes(), "\n"), nil
}

func check(v any) error {
	switch x := v.(type) {
	case nil, bool, int, int8, int16, int32, int64, uint, uint8, uint16, uint32, uint64, json.Number:
		return nil
	case float32:
		return checkFloat(float64(x))
	case float64:
		return checkFloat(x)
	case string:
		if !utf8.ValidString(x) {
			return ErrBadText
		}
		return nil
	case map[string]any:
		for k, val := range x {
			if !utf8.ValidString(k) {
				return ErrBadText
			}
			if err := check(val); err != nil {
				return err
			}
		}
		return nil
	case map[string]string:
		for k, val := range x {
			if !utf8.ValidString(k) || !utf8.ValidString(val) {
				return ErrBadText
			}
		}
		return nil
	case []any:
		for _, val := range x {
			if err := check(val); err != nil {
				return err
			}
		}
		return nil
	case []map[string]any:
		for _, val := range x {
			if err := check(val); err != nil {
				return err
			}
		}
		return nil
	case []string:
		for _, val := range x {
			if !utf8.ValidString(val) {
				return ErrBadText
			}
		}
		return nil
	default:
		return ErrUnsupported
	}
}

func checkFloat(f float64) error {
	if f != f || f > 1.7976931348623157e308 || f < -1.7976931348623157e308 {
		return ErrUnsupported
	}
	return nil
}
