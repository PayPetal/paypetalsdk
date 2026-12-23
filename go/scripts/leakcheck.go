//go:build ignore

// Fails if any file in the module (everything a Go module publishes), or its path, matches an
// internal-name pattern, or is a .env file.
//
//	go run scripts/leakcheck.go
//
// The patterns are deliberately not in this repository. They are read from the PAYPETAL_LEAK_PATTERNS
// environment variable (CI secret), or from ../internal/leak-patterns.txt in the SDK workspace: one
// regular expression per line, # for comments.
package main

import (
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"regexp"
	"strings"
)

// .env files must never be published. Internal note file names are covered by the patterns, which are
// also matched against every path.
var forbiddenNames = regexp.MustCompile(`(^|/)\.env[^/]*$`)

func patterns() ([]*regexp.Regexp, error) {
	text := os.Getenv("PAYPETAL_LEAK_PATTERNS")
	if strings.TrimSpace(text) == "" {
		b, err := os.ReadFile(filepath.Join("..", "internal", "leak-patterns.txt"))
		if err != nil {
			return nil, fmt.Errorf("no patterns: set PAYPETAL_LEAK_PATTERNS or provide ../internal/leak-patterns.txt")
		}
		text = string(b)
	}
	var out []*regexp.Regexp
	for _, line := range strings.Split(text, "\n") {
		line = strings.TrimSpace(line)
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		re, err := regexp.Compile(line)
		if err != nil {
			return nil, fmt.Errorf("bad pattern on line %q", line)
		}
		out = append(out, re)
	}
	if len(out) == 0 {
		return nil, fmt.Errorf("no patterns found")
	}
	return out, nil
}

func main() {
	pats, err := patterns()
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
	var hits []string
	files := 0
	err = filepath.WalkDir(".", func(p string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		if d.IsDir() {
			if d.Name() == ".git" { // a module zip has every other file, hidden ones included
				return filepath.SkipDir
			}
			return nil
		}
		files++
		rel := filepath.ToSlash(p)
		if forbiddenNames.MatchString(rel) {
			hits = append(hits, rel+": forbidden file")
		}
		b, err := os.ReadFile(p)
		if err != nil {
			return err
		}
		for i, re := range pats {
			if re.Match(b) || re.MatchString(rel) {
				// Print the pattern number, not the pattern, so CI logs don't reveal it either.
				hits = append(hits, fmt.Sprintf("%s: matches internal pattern #%d", rel, i+1))
			}
		}
		return nil
	})
	if err != nil {
		fmt.Fprintln(os.Stderr, err)
		os.Exit(2)
	}
	if len(hits) > 0 {
		fmt.Fprintln(os.Stderr, "Internal references found in publishable files:\n  "+strings.Join(hits, "\n  "))
		os.Exit(1)
	}
	fmt.Printf("no internal references in %d publishable files\n", files)
}
