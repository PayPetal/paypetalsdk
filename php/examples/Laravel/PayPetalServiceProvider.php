<?php

// Register in bootstrap/providers.php (Laravel 11+) or config/app.php. Put the keys in .env:
//   PAYPETAL_ENVIRONMENT=production  PAYPETAL_APP_ID=...  PAYPETAL_SECRET_KEY=...
//   PAYPETAL_WEBHOOK_SECRET=...

declare(strict_types=1);

namespace PayPetal\Examples\Laravel;

use Illuminate\Contracts\Cache\Repository as Cache;
use Illuminate\Contracts\Container\Container;
use Illuminate\Support\ServiceProvider;
use PayPetal\PayPetalClient;
use PayPetal\TokenStore\PsrSimpleCacheTokenStore;

final class PayPetalServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        $this->app->singleton(PayPetalClient::class, static fn (Container $app): PayPetalClient => new PayPetalClient([
            // Laravel's cache implements PSR-16. Sharing the token through it means PHP-FPM workers don't each
            // log in on every request. Use a cache only your servers can read (memcached, database).
            'tokenStore' => new PsrSimpleCacheTokenStore($app->make(Cache::class)),
        ]));
    }
}
