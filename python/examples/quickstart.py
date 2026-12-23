"""Create a payment link and check the transaction.

    export PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=...
    python examples/quickstart.py
"""

from __future__ import annotations

from paypetal import PayPetal


def main(paypetal: PayPetal) -> None:
    link = paypetal.payments.create(
        amount="2500.00",  # naira, as a string (or Decimal); floats are rejected
        description="Order #1001",
        redirect_url="https://shop.example.com/orders/1001",
    )
    print("Send your customer to:", link.payment_url)
    print("Store this reference with the order:", link.reference)

    txn = paypetal.transactions.retrieve(link.reference)
    print("Transaction status:", txn.status)


if __name__ == "__main__":
    with PayPetal(environment="sandbox") as client:
        main(client)
