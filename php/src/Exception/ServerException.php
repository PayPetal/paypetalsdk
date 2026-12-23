<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** PayPetal returned a server error (5xx) or an unreadable response. */
class ServerException extends PayPetalException
{
}
