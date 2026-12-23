<?php

declare(strict_types=1);

namespace PayPetal\Exception;

/** A webhook signature did not match any secret, or the payload was malformed. */
class SignatureVerificationException extends PayPetalException
{
}
