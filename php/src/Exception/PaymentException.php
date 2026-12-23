<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** A payment rule rejected the request (insufficient balance, expired code, ...). */
class PaymentException extends PayPetalException
{
}
