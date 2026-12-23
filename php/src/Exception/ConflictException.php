<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** The request conflicts with the current state, such as a duplicate. */
class ConflictException extends PayPetalException
{
}
