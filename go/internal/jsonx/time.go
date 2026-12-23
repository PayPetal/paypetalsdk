package jsonx

import (
	"strings"
	"time"
)

// ParseTimestamp reads an ISO-8601 timestamp that has a time zone.
func ParseTimestamp(v any) (time.Time, bool) {
	s, ok := v.(string)
	if !ok || len(s) < 16 {
		return time.Time{}, false
	}
	s = strings.TrimSpace(s)
	if len(s) > 10 && s[10] == ' ' {
		s = s[:10] + "T" + s[11:]
	}
	for _, layout := range []string{time.RFC3339Nano, "2006-01-02T15:04:05.999999999Z0700"} {
		if t, err := time.Parse(layout, s); err == nil {
			return t, true
		}
	}
	return time.Time{}, false
}
