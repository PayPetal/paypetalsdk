package jsonx

import (
	"reflect"
	"strings"
)

var anyMapType = reflect.TypeOf(map[string]any(nil))

// Into fills the struct pointed to by dst from a parsed JSON object, using `json` tags. A field named
// Raw of type map[string]any receives the whole object, so unknown fields are never lost. Values of
// the wrong type are skipped (left at their zero value) rather than failing the call.
func Into(dst any, src map[string]any) {
	v := reflect.ValueOf(dst)
	if v.Kind() != reflect.Pointer || v.IsNil() {
		return
	}
	fill(v.Elem(), src)
}

func fill(s reflect.Value, src map[string]any) {
	t := s.Type()
	for i := 0; i < t.NumField(); i++ {
		f := t.Field(i)
		fv := s.Field(i)
		if f.Anonymous && f.Type.Kind() == reflect.Struct {
			fill(fv, src)
			continue
		}
		if !f.IsExported() {
			continue
		}
		if f.Name == "Raw" && f.Type == anyMapType {
			fv.Set(reflect.ValueOf(src))
			continue
		}
		name := strings.Split(f.Tag.Get("json"), ",")[0]
		if name == "" || name == "-" {
			continue
		}
		if val, ok := src[name]; ok && val != nil {
			set(fv, val)
		}
	}
}

func set(fv reflect.Value, val any) {
	switch fv.Kind() {
	case reflect.String:
		if s, ok := val.(string); ok {
			fv.SetString(s)
		}
	case reflect.Bool:
		if b, ok := val.(bool); ok {
			fv.SetBool(b)
		}
	case reflect.Int, reflect.Int64:
		switch n := val.(type) {
		case int64:
			fv.SetInt(n)
		case string:
			if i, ok := parseInt(n); ok {
				fv.SetInt(i)
			}
		}
	case reflect.Map:
		if m, ok := val.(map[string]any); ok && fv.Type() == anyMapType {
			fv.Set(reflect.ValueOf(m))
		}
	case reflect.Pointer:
		if m, ok := val.(map[string]any); ok && fv.Type().Elem().Kind() == reflect.Struct {
			p := reflect.New(fv.Type().Elem())
			fill(p.Elem(), m)
			fv.Set(p)
		}
	case reflect.Slice:
		items, ok := val.([]any)
		if !ok {
			return
		}
		out := reflect.MakeSlice(fv.Type(), 0, len(items))
		for _, it := range items {
			e := reflect.New(fv.Type().Elem()).Elem()
			set(e, it)
			if e.Kind() == reflect.Pointer && e.IsNil() {
				continue
			}
			out = reflect.Append(out, e)
		}
		fv.Set(out)
	case reflect.Interface:
		fv.Set(reflect.ValueOf(val))
	}
}
