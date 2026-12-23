"""TrustVault escrow: the customer pays into escrow and approves each release with a code.

    python examples/trustvault.py 654321
"""

from __future__ import annotations

import sys

from paypetal import PayPetal


def main(paypetal: PayPetal, code_from_customer: str) -> None:
    customer = paypetal.customers.create(fullname="Ada Example", email="ada@example.com", phone_number="+2348000000001")

    created = paypetal.trust_vault.create(
        customer_id=customer.customer_id,
        amount="20000",
        type="ONETIME",
        fee_payer="SENDER",
        description="Apartment deposit",
        redirect_url="https://shop.example.com/escrow/done",
    )
    print("Customer pays here:", created.payment_info.payment_url, f"(reference_id {created.reference_id})")

    # Later, once the agreement is PAID and the customer is ready to release:
    paypetal.trust_vault.request_release_code(created.agreement.reference)  # the customer receives a code
    release = paypetal.trust_vault.release(created.agreement.reference, code_from_customer)
    print("Released", release.released_now, "remaining", release.remaining_amount)


if __name__ == "__main__":
    with PayPetal(environment="sandbox") as client:
        main(client, sys.argv[1] if len(sys.argv) > 1 else "")
