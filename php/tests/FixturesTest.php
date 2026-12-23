<?php

declare(strict_types=1);

namespace PayPetal\Tests;

use PHPUnit\Framework\Attributes\DataProvider;
use PHPUnit\Framework\TestCase;

final class FixturesTest extends TestCase
{
    /** @return iterable<string, array{string}> */
    public static function fixtures(): iterable
    {
        foreach (FixtureRunner::fixtures() as $path) {
            yield substr($path, strlen(__DIR__ . '/fixtures/')) => [$path];
        }
    }

    #[DataProvider('fixtures')]
    public function testFixture(string $path): void
    {
        $fx = json_decode((string) file_get_contents($path), true, 512, JSON_THROW_ON_ERROR);
        self::assertIsArray($fx);
        $runner = new FixtureRunner();
        $failures = ($fx['kind'] ?? null) === 'webhook' ? $runner->runWebhooks($fx) : $runner->runApi($fx);
        self::assertSame([], $failures, implode("\n", $failures));
    }
}
