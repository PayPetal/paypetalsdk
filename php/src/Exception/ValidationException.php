<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** A field is missing or invalid. Also thrown locally, before anything is sent. */
class ValidationException extends PayPetalException
{
}
