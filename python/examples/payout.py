"""Send a payout and authorize it with the code PayPetal sends to the business owner.

    python examples/payout.py 123456
"""

from __future__ import annotations

import sys
import time

from paypetal import ConnectionError, PayPetal, PayPetalError


def main(paypetal: PayPetal, code: str) -> None:
    wallet = paypetal.payouts.get_wallet()
    account = paypetal.banks.resolve_account(account_number="0123456789", bank_code="000013")
    print(f"Paying {account.account_name} at {account.bank_name}")

    # Persist your own reference BEFORE calling, so you can safely retry after a crash.
    reference = f"vendor-payout-{int(time.time() * 1000)}"
    payout = paypetal.payouts.create(
        source_id=wallet.id,
        amount="15000.00",
        bank_code=account.bank_code,
        account_number=account.account_number,
        description="Vendor settlement",
        reference=reference,
    )

    if payout.status == "AWAITING_AUTHORIZATION":
        try:
            authorized = paypetal.payouts.authorize(payout.id, code)
            print("Payout is now", authorized.status)
        except PayPetalError as err:
            if err.outcome_unknown:
                # Never retry authorize blindly: check where the payout is first.
                current = paypetal.payouts.retrieve(payout.id)
                print("Authorization outcome was unknown; payout is", current.status)
            elif isinstance(err, ConnectionError):
                print("Could not reach PayPetal; nothing was sent:", err)
            else:
                raise


if __name__ == "__main__":
    with PayPetal(environment="sandbox") as client:
        main(client, sys.argv[1] if len(sys.argv) > 1 else "")
