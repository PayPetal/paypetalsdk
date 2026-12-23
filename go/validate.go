package paypetal

import (
	"crypto/rand"
	"encoding/hex"
	"net/url"
	"regexp"
	"strconv"
	"strings"
)

var (
	amountPattern        = regexp.MustCompile(`^\d+(\.\d{1,2})?$`)
	bankCodePattern      = regexp.MustCompile(`^\d{3,6}$`)
	accountNumberPattern = regexp.MustCompile(`^\d{10}$`)
	codePattern          = regexp.MustCompile(`^\d{6}$`)
)

// generateReference returns "pp_sdk_" + 32 hex characters (128 random bits).
func generateReference() string {
	b := make([]byte, 16)
	if _, err := rand.Read(b); err != nil {
		panic("paypetal: crypto/rand failed: " + err.Error())
	}
	return "pp_sdk_" + hex.EncodeToString(b)
}

// checkAmount accepts a decimal string with up to 2 places that is greater than 0.
func checkAmount(value, param, reference string) (string, error) {
	if value == "" {
		return "", validationError(param, param+" is required.", reference, "missing_parameter")
	}
	if !amountPattern.MatchString(value) {
		return "", validationError(param,
			param+` must be a positive amount with up to 2 decimal places, such as "2500.00".`, reference,
			"invalid_amount")
	}
	if strings.Trim(value, "0.") == "" {
		return "", validationError(param, param+" must be greater than 0.", reference, "invalid_amount")
	}
	return value, nil
}

func checkCurrency(value, reference string) (string, error) {
	if value == "" || value == NGN {
		return NGN, nil
	}
	return "", validationError("currency", `currency must be "NGN".`, reference, "invalid_currency")
}

func required(value, param, reference string) (string, error) {
	if strings.TrimSpace(value) == "" {
		return "", validationError(param, param+" is required.", reference, "missing_parameter")
	}
	return value, nil
}

func matching(value string, re *regexp.Regexp, param, message, reference string) (string, error) {
	if !re.MatchString(value) {
		return "", invalidParam(param, message, reference)
	}
	return value, nil
}

// pathSegment is a required, percent-encoded path segment.
func pathSegment(value, param string) (string, error) {
	v, err := required(value, param, "")
	if err != nil {
		return "", err
	}
	return escape(v), nil
}

// escape percent-encodes everything except RFC 3986 unreserved characters.
func escape(s string) string {
	const hexUpper = "0123456789ABCDEF"
	var b strings.Builder
	for i := 0; i < len(s); i++ {
		c := s[i]
		if ('a' <= c && c <= 'z') || ('A' <= c && c <= 'Z') || ('0' <= c && c <= '9') ||
			c == '-' || c == '.' || c == '_' || c == '~' {
			b.WriteByte(c)
		} else {
			b.WriteByte('%')
			b.WriteByte(hexUpper[c>>4])
			b.WriteByte(hexUpper[c&0xf])
		}
	}
	return b.String()
}

func checkBankCode(value, reference string) (string, error) {
	if _, err := required(value, "bankCode", reference); err != nil {
		return "", err
	}
	return matching(value, bankCodePattern, "bankCode", "bankCode must be 3 to 6 digits.", reference)
}

func checkAccountNumber(value, reference string) (string, error) {
	if _, err := required(value, "accountNumber", reference); err != nil {
		return "", err
	}
	return matching(value, accountNumberPattern, "accountNumber", "accountNumber must be 10 digits (NUBAN).",
		reference)
}

// checkCode accepts a 6-digit code. The value is never echoed.
func checkCode(value string) (string, error) {
	if !codePattern.MatchString(value) {
		return "", invalidParam("code", "code must be the 6-digit code that was sent.", "")
	}
	return value, nil
}

func checkURL(value, param, reference string) (string, error) {
	if _, err := required(value, param, reference); err != nil {
		return "", err
	}
	u, err := url.Parse(value)
	ok := err == nil && (strings.EqualFold(u.Scheme, "http") || strings.EqualFold(u.Scheme, "https")) &&
		u.Host != ""
	if !ok {
		return "", invalidParam(param, param+" must be an absolute http(s) URL.", reference)
	}
	return value, nil
}

func pageQuery(p *ListParams) ([][2]string, error) {
	var out [][2]string
	if p == nil {
		return out, nil
	}
	if p.Page != nil {
		if *p.Page < 1 {
			return nil, invalidParam("page", "page must be an integer of 1 or more.", "")
		}
		out = append(out, [2]string{"page", strconv.Itoa(*p.Page)})
	}
	if p.Size != nil {
		if *p.Size < 1 {
			return nil, invalidParam("size", "size must be an integer of 1 or more.", "")
		}
		out = append(out, [2]string{"size", strconv.Itoa(*p.Size)})
	}
	return out, nil
}

func checkMilestones(value []MilestoneParams, param, reference string) ([]any, error) {
	if len(value) == 0 {
		return nil, validationError(param, param+" must be a non-empty list.", reference, "invalid_milestones")
	}
	out := make([]any, 0, len(value))
	for i, m := range value {
		p := param + "[" + strconv.Itoa(i) + "]"
		amount, err := checkAmount(m.Amount, p+".amount", reference)
		if err != nil {
			return nil, err
		}
		entry := map[string]any{"amount": amount}
		if m.Description != nil {
			d, err := required(*m.Description, p+".description", reference)
			if err != nil {
				return nil, err
			}
			entry["description"] = d
		}
		out = append(out, entry)
	}
	return out, nil
}
