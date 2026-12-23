<?php

// Copies the shared fixtures from the monorepo's spec/fixtures into tests/fixtures.
//   php scripts/sync-fixtures.php          copy
//   php scripts/sync-fixtures.php --check  fail if tests/fixtures drifted (CI)

declare(strict_types=1);

$here = dirname(__DIR__);
$src = dirname($here) . '/spec/fixtures';
$dst = $here . '/tests/fixtures';

/** @return array<string, string> */
function files(string $root): array
{
    if (!is_dir($root)) {
        return [];
    }
    $out = [];
    $it = new RecursiveIteratorIterator(new RecursiveDirectoryIterator($root, FilesystemIterator::SKIP_DOTS));
    foreach ($it as $f) {
        /** @var SplFileInfo $f */
        $out[substr($f->getPathname(), strlen($root) + 1)] = (string) file_get_contents($f->getPathname());
    }
    ksort($out);

    return $out;
}

if (!is_dir($src)) {
    echo "No ../spec/fixtures (standalone checkout); using tests/fixtures as is.\n";
    exit(0);
}
if (in_array('--check', $argv, true)) {
    if (files($src) !== files($dst)) {
        fwrite(STDERR, "tests/fixtures is out of date. Run: php scripts/sync-fixtures.php\n");
        exit(1);
    }
    echo 'fixtures in sync (' . count(files($src)) . " files)\n";
    exit(0);
}
foreach (array_keys(files($dst)) as $rel) {
    unlink($dst . '/' . $rel);
}
foreach (files($src) as $rel => $content) {
    $path = $dst . '/' . $rel;
    if (!is_dir(dirname($path))) {
        mkdir(dirname($path), 0777, true);
    }
    file_put_contents($path, $content);
}
echo 'synced ' . count(files($dst)) . " fixture files\n";
