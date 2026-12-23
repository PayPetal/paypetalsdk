<?php

// Fails if anything that would be published mentions an internal name, path or note.
// Scans the source tree and, if present, every file inside build/*.zip (from `composer archive`).
//   php scripts/check-internal-leaks.php
//
// The patterns are deliberately not in this repository. They are read from the PAYPETAL_LEAK_PATTERNS
// environment variable (a CI secret), or from ../internal/leak-patterns.txt in the SDK workspace: one
// regular expression per line (a leading (?i) means case-insensitive), # for comments.

declare(strict_types=1);

$root = dirname(__DIR__);
$targets = ['src', 'examples', 'README.md', 'CHANGELOG.md', 'SECURITY.md', 'composer.json'];
// Files that must never be inside a published archive (internal note names are covered by the patterns,
// which are also matched against every path).
$forbidden = '#(^|/)(\.env[^/]*|tests/.*|composer\.lock)$#';

$text = (string) getenv('PAYPETAL_LEAK_PATTERNS');
if (trim($text) === '') {
    $file = dirname($root) . '/internal/leak-patterns.txt';
    if (!is_file($file)) {
        fwrite(STDERR, "no patterns: set PAYPETAL_LEAK_PATTERNS or provide ../internal/leak-patterns.txt\n");
        exit(2);
    }
    $text = (string) file_get_contents($file);
}
$patterns = [];
foreach (preg_split('/\R/', $text) ?: [] as $line) {
    $line = trim($line);
    if ($line === '' || str_starts_with($line, '#')) {
        continue;
    }
    $re = "\x01" . $line . "\x01";
    if (@preg_match($re, '') === false) {
        fwrite(STDERR, 'bad pattern #' . (count($patterns) + 1) . "\n");
        exit(2);
    }
    $patterns[] = $re;
}
if ($patterns === []) {
    fwrite(STDERR, "no patterns found\n");
    exit(2);
}

$hits = [];
$files = 0;
$scan = static function (string $name, string $text) use ($patterns, &$hits, &$files): void {
    $files++;
    // Report the pattern number, not the pattern, so CI logs don't reveal it either.
    foreach ($patterns as $i => $re) {
        if (preg_match($re, $text) === 1 || preg_match($re, $name) === 1) {
            $hits[] = "$name: matches internal pattern #" . ($i + 1);
        }
    }
};
foreach ($targets as $t) {
    $p = "$root/$t";
    if (is_file($p)) {
        $scan($t, (string) file_get_contents($p));
    } elseif (is_dir($p)) {
        foreach (new RecursiveIteratorIterator(new RecursiveDirectoryIterator($p, FilesystemIterator::SKIP_DOTS)) as $f) {
            /** @var SplFileInfo $f */
            $scan(substr($f->getPathname(), strlen($root) + 1), (string) file_get_contents($f->getPathname()));
        }
    }
}
foreach (glob("$root/build/*.zip") ?: [] as $zipPath) {
    $zip = new ZipArchive();
    if ($zip->open($zipPath) !== true) {
        $hits[] = basename($zipPath) . ': cannot open';
        continue;
    }
    for ($i = 0; $i < $zip->numFiles; $i++) {
        $name = (string) $zip->getNameIndex($i);
        if (preg_match($forbidden, $name) === 1) {
            $hits[] = basename($zipPath) . ": forbidden file $name";
        }
        $scan(basename($zipPath) . ":$name", (string) $zip->getFromIndex($i));
    }
    $zip->close();
}
if ($hits !== []) {
    fwrite(STDERR, "Internal references found in publishable files:\n  " . implode("\n  ", $hits) . "\n");
    exit(1);
}
echo "no internal references in $files publishable files\n";
