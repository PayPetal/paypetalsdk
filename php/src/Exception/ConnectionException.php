<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** No response was received: DNS, connection, TLS, timeout or reset. */
class ConnectionException extends PayPetalException
{
}
