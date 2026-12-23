"""The async client has the same methods; every call is awaited."""

from __future__ import annotations

import asyncio

from paypetal import AsyncPayPetal


async def main(paypetal: AsyncPayPetal) -> None:
    link = await paypetal.payments.create(
        amount="2500.00", description="Order #1001", redirect_url="https://shop.example.com/orders/1001"
    )
    print(link.payment_url)

    async for payout in paypetal.payouts.list(size=100):  # every page
        print(payout.reference, payout.status, payout.amount)


if __name__ == "__main__":

    async def run() -> None:
        async with AsyncPayPetal(environment="sandbox") as client:
            await main(client)

    asyncio.run(run())
