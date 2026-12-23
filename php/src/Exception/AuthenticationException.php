<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** Login failed or the access token was rejected. Check the app ID, secret key and environment. */
class AuthenticationException extends PayPetalException
{
}
