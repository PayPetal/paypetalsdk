//go:build ignore

// Copies the shared fixtures (../spec/fixtures) into testdata/fixtures.
//
//	go run scripts/syncfixtures.go [--check]
//
// With --check it only reports whether the copy is up to date (exit code 1 if not).
package main

import (
	"bytes"
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"slices"
)

func list(root string) (map[string]bool, error) {
	out := map[string]bool{}
	err := filepath.WalkDir(root, func(p string, d fs.DirEntry, err error) error {
		if err != nil || d.IsDir() {
			return err
		}
		rel, _ := filepath.Rel(root, p)
		out[filepath.ToSlash(rel)] = true
		return nil
	})
	return out, err
}

func main() {
	check := slices.Contains(os.Args[1:], "--check")
	src, dst := filepath.Join("..", "spec", "fixtures"), filepath.Join("testdata", "fixtures")
	if st, err := os.Stat(src); err != nil || !st.IsDir() {
		if _, err := os.Stat(dst); check && err == nil {
			fmt.Println("spec/fixtures not found; skipping the check (standalone checkout)")
			return
		}
		fmt.Fprintln(os.Stderr, "spec/fixtures not found")
		os.Exit(1)
	}
	want, err := list(src)
	if err != nil {
		panic(err)
	}
	have, _ := list(dst)
	var diffs []string
	for f := range want {
		a, _ := os.ReadFile(filepath.Join(src, f))
		b, err := os.ReadFile(filepath.Join(dst, f))
		if err != nil || !bytes.Equal(a, b) {
			diffs = append(diffs, f)
		}
	}
	for f := range have {
		if !want[f] {
			diffs = append(diffs, f+" (extra)")
		}
	}
	slices.Sort(diffs)
	if check {
		if len(diffs) > 0 {
			fmt.Fprintln(os.Stderr, "fixtures out of sync:", diffs)
			os.Exit(1)
		}
		fmt.Printf("fixtures in sync (%d files)\n", len(want))
		return
	}
	for f := range have {
		if !want[f] {
			_ = os.Remove(filepath.Join(dst, f))
		}
	}
	for f := range want {
		b, err := os.ReadFile(filepath.Join(src, f))
		if err != nil {
			panic(err)
		}
		t := filepath.Join(dst, f)
		if err := os.MkdirAll(filepath.Dir(t), 0o755); err != nil {
			panic(err)
		}
		if err := os.WriteFile(t, b, 0o644); err != nil {
			panic(err)
		}
	}
	fmt.Printf("synced %d fixture files\n", len(want))
}
