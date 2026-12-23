"""Resources for the async client. GENERATED from ``_sync.py`` by ``scripts/gen_async.py``: do not edit."""

from __future__ import annotations

import builtins
from collections.abc import Awaitable, Callable, Mapping
from decimal import Decimal
from typing import Any, Generic, TypeVar

from .. import _validate as v
from .._errors import ValidationError
from .._pagination import AsyncPage, AsyncPageRequest
from .._requester import ApiResponse, RequestSpec, RetryPolicy, AsyncRequester
from ..types import (
    Bank,
    BankAccountResolution,
    Collection,
    Customer,
    PaymentLink,
    Payout,
    PayoutAccount,
    PayoutWallet,
    SubWallet,
    Transaction,
    TrustCoreAgreement,
    TrustCoreAgreementCreated,
    TrustCoreDisbursement,
    TrustCoreMilestone,
    TrustCoreMilestoneRelease,
    TrustVaultAgreement,
    TrustVaultAgreementCreated,
    TrustVaultRelease,
    TrustVaultReleaseCode,
)
from ._specs import (
    CHECKOUT_REFERENCE,
    CUSTOMER_ID,
    PAYOUT_REFERENCE,
    SOURCE_ID,
    TRUSTCORE_RELEASE_UNCONFIRMED,
    TRUSTVAULT_RELEASE_UNCONFIRMED,
    Amount,
    with_field,
)

T = TypeVar("T")
R = TypeVar("R", bound="_Resource")


class _WithResponse(Generic[R]):
    """``client.payouts.with_response.create(...)`` returns an :class:`ApiResponse` with ``data``, ``status``
    and ``headers`` instead of the bare result."""

    def __init__(self, resource: R) -> None:
        self._resource = resource

    def __getattr__(self, name: str) -> Callable[..., Awaitable[ApiResponse[Any]]]:
        clone = type(self._resource)(self._resource._r, raw=True)
        return getattr(clone, name)  # type: ignore[no-any-return]


class _Resource:
    def __init__(self, requester: AsyncRequester, *, raw: bool = False) -> None:
        self._r = requester
        self._raw = raw

    @property
    def with_response(self: R) -> _WithResponse[R]:
        return _WithResponse(self)

    async def _call(self, spec: RequestSpec, wrap: Callable[[Any], T]) -> T:
        res = await self._r.request(spec)
        data = wrap(res.data)
        if self._raw:
            return ApiResponse(data, res.status, res.headers, res.response_code, res.message)  # type: ignore[return-value]
        return data

    def _list(self, path: str, wrap: Callable[[Any], T], page: int | None, size: int | None,
              extra: Mapping[str, str] | None = None) -> AsyncPageRequest[T]:
        params = v.page_params(page, size)

        async def fetch(p: dict[str, int]) -> Any:
            return (await self._r.request(RequestSpec("GET", path, "read", query={**(extra or {}), **p}))).data

        async def first() -> AsyncPage[T]:
            return AsyncPage(await fetch(params), params, wrap, fetch)

        return AsyncPageRequest(first)


def _str(value: Any) -> str:
    return value if isinstance(value, str) else str(value)


# ---------------------------------------------------------------- customers


class AsyncCustomers(_Resource):
    async def create(self, *, fullname: str, email: str, phone_number: str) -> Customer:
        """Creates a customer. Not retried automatically after a timeout or server error: a lost response raises
        an error with ``outcome_unknown=True``; list your customers before trying again."""
        body = {
            "fullname": v.required(fullname, "fullname"),
            "email": v.required(email, "email"),
            "phoneNumber": v.required(phone_number, "phoneNumber"),
        }
        return await self._call(RequestSpec("POST", "/api/v1/customer", "unsafe", body=body, check_hint="customers.list()"),
                          Customer)

    async def retrieve(self, customer_id: str) -> Customer:
        return await self._call(RequestSpec("GET", f"/api/v1/customer/{v.path(customer_id, 'customerId')}", "read"), Customer)

    async def update(self, customer_id: str, *, fullname: str | None = None, email: str | None = None,
               phone_number: str | None = None) -> Customer:
        """Changes only the fields you pass."""
        body: dict[str, str] = {}
        for key, value in (("fullname", fullname), ("email", email), ("phoneNumber", phone_number)):
            s = v.optional(value, key)
            if s is not None:
                body[key] = s
        if not body:
            raise ValidationError("Pass at least one field to update.", type="validation_error",
                                  code="missing_parameter")
        return await self._call(
            RequestSpec("PUT", f"/api/v1/customer/{v.path(customer_id, 'customerId')}", "unsafe", body=body,
                        check_hint="customers.retrieve(customer_id)"),
            Customer,
        )

    async def delete(self, customer_id: str) -> str:
        """Deletes a customer. Returns PayPetal's confirmation message."""
        return await self._call(
            RequestSpec("DELETE", f"/api/v1/customer/{v.path(customer_id, 'customerId')}", "unsafe",
                        check_hint="customers.retrieve(customer_id)"),
            _str,
        )

    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[Customer]:
        return self._list("/api/v1/customer/all", Customer, page, size)


# ---------------------------------------------------------------- payments, collections, transactions


def _checkout_reference(given: str | None) -> str:
    if given is None:
        return v.generate_reference()
    ref = v.required(given, "reference")
    return v.pattern(ref, CHECKOUT_REFERENCE, "reference",
                     'reference must be 14 to 64 characters: letters, digits, "-", "_" or ".".', ref)


class AsyncPayments(_Resource):
    async def create(self, *, amount: Amount, description: str, redirect_url: str, currency: str | None = None,
               reference: str | None = None, metadata: Mapping[str, Any] | None = None) -> PaymentLink:
        """Creates a payment link. Safe to retry: the same ``reference`` returns the same link, so the SDK retries
        timeouts and server errors with the reference it pinned (generated if you omit it)."""
        ref = _checkout_reference(reference)
        body: dict[str, Any] = {
            "reference": ref,
            "amount": v.amount(amount, "amount", ref),
            "currency": v.currency(currency, ref),
            "description": v.required(description, "description", ref),
            "redirectUrl": v.url(redirect_url, "redirectUrl", ref),
        }
        meta = v.metadata(metadata, ref)
        if meta is not None:
            body["metadata"] = meta
        return await self._call(
            RequestSpec("POST", "/api/v1/pay/initiate", "idempotent", body=body, reference=ref,
                        check_hint="transactions.retrieve(reference)"),
            lambda d: PaymentLink(with_field(d, "reference", ref)),
        )


class AsyncCollections(_Resource):
    async def create(self, *, amount: Amount, description: str, currency: str | None = None,
               destination_account_id: str | None = None, reference: str | None = None,
               metadata: Mapping[str, Any] | None = None) -> Collection:
        """Opens a one-time virtual account for a bank transfer. Safe to retry while it is pending."""
        ref = _checkout_reference(reference)
        body: dict[str, Any] = {
            "reference": ref,
            "amount": v.amount(amount, "amount", ref),
            "currency": v.currency(currency, ref),
            "description": v.required(description, "description", ref),
        }
        dest = v.optional(destination_account_id, "destinationAccountId", ref)
        if dest is not None:
            body["destinationAccountId"] = dest
        meta = v.metadata(metadata, ref)
        if meta is not None:
            body["metadata"] = meta
        return await self._call(
            RequestSpec("POST", "/api/v1/collect/initiate", "idempotent", body=body, reference=ref,
                        check_hint="transactions.retrieve(reference)"),
            lambda d: Collection(with_field(d, "reference", ref)),
        )


class AsyncTransactions(_Resource):
    async def retrieve(self, reference_or_transaction_id: str) -> Transaction:
        """Retrieves a payment or collection by your ``reference`` or PayPetal's ``transactionId``."""
        return await self._call(
            RequestSpec("GET", f"/api/v1/transaction/{v.path(reference_or_transaction_id, 'referenceOrTransactionId')}",
                        "read"),
            Transaction,
        )


# ---------------------------------------------------------------- banks, sub-wallets, payout accounts


class AsyncBanks(_Resource):
    async def list(self) -> builtins.list[Bank]:
        """Supported banks and their codes."""
        return await self._call(RequestSpec("GET", "/api/v1/account/banks", "read"),
                          lambda d: [Bank(x) for x in (d or [])])

    async def resolve_account(self, *, account_number: str, bank_code: str) -> BankAccountResolution:
        """Looks up the account name. Has no side effects, so it is retried like a read."""
        body = {"accountNumber": v.account_number(account_number), "bankCode": v.bank_code(bank_code)}
        return await self._call(RequestSpec("POST", "/api/v1/account/bank/validate", "read", body=body),
                          BankAccountResolution)


class AsyncSubWallets(_Resource):
    async def create(self, *, name: str, reference: str, currency: str | None = None) -> SubWallet:
        """Creates a sub-wallet. Not retried automatically: on ``outcome_unknown``, call
        ``sub_wallets.retrieve(reference)`` before trying again."""
        ref = v.required(reference, "reference")
        body = {"name": v.required(name, "name", ref), "currency": v.currency(currency, ref), "reference": ref}
        return await self._call(
            RequestSpec("POST", "/api/v1/account/subwallet/create", "unsafe", body=body, reference=ref,
                        check_hint="sub_wallets.retrieve(reference)"),
            SubWallet,
        )

    async def retrieve(self, reference: str) -> SubWallet:
        """Retrieves a sub-wallet by the reference you gave it (case-insensitive)."""
        return await self._call(
            RequestSpec("GET", "/api/v1/account/subwallet", "read", query={"recordId": v.required(reference, "reference")}),
            SubWallet,
        )

    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[SubWallet]:
        return self._list("/api/v1/account/subwallets", SubWallet, page, size)


class AsyncPayoutAccounts(_Resource):
    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[PayoutAccount]:
        return self._list("/api/v1/escrow/payout-accounts", PayoutAccount, page, size)

    async def add(self, customer_id: str, *, account_number: str, bank_code: str) -> PayoutAccount:
        """Adds a customer's payout bank account. Not retried automatically."""
        body = {"accountNumber": v.account_number(account_number), "bankCode": v.bank_code(bank_code)}
        return await self._call(
            RequestSpec("POST", f"/api/v1/escrow/payout-accounts/{v.path(customer_id, 'customerId')}", "unsafe",
                        body=body, check_hint="payout_accounts.list()"),
            PayoutAccount,
        )

    async def update(self, customer_id: str, *, account_number: str, bank_code: str) -> PayoutAccount:
        """Replaces a customer's payout bank account. Not retried automatically."""
        body = {"accountNumber": v.account_number(account_number), "bankCode": v.bank_code(bank_code)}
        return await self._call(
            RequestSpec("PUT", f"/api/v1/escrow/payout-accounts/{v.path(customer_id, 'customerId')}", "unsafe",
                        body=body, check_hint="payout_accounts.list()"),
            PayoutAccount,
        )

    async def remove(self, customer_id: str) -> str:
        """Removes a customer's payout bank account. Returns PayPetal's confirmation message."""
        return await self._call(
            RequestSpec("DELETE", f"/api/v1/escrow/payout-accounts/{v.path(customer_id, 'customerId')}", "unsafe",
                        check_hint="payout_accounts.list()"),
            _str,
        )


# ---------------------------------------------------------------- payouts


class AsyncPayouts(_Resource):
    async def create(self, *, source_id: str, amount: Amount, bank_code: str, account_number: str,
               description: str | None = None, reference: str | None = None) -> Payout:
        """Sends money to a bank account. Safe to retry: the same ``reference`` returns the original payout and
        never pays twice, so the SDK retries timeouts and server errors with the reference it pinned.

        If ``authorization_required`` is true, pass the 6-digit code sent to the business owner to
        :meth:`authorize`."""
        if reference is None:
            ref = v.generate_reference()
        else:
            ref = v.pattern(v.required(reference, "reference"), PAYOUT_REFERENCE, "reference",
                            'reference must be up to 64 characters: letters, digits, "-", "_" or ".".', reference)
        body: dict[str, Any] = {
            "sourceId": v.pattern(v.required(source_id, "sourceId", ref), SOURCE_ID, "sourceId",
                                  "sourceId must be your payout wallet id or a sub-wallet id.", ref),
            "amount": v.amount(amount, "amount", ref),
            "bankCode": v.bank_code(bank_code, ref),
            "accountNumber": v.account_number(account_number, ref),
            "reference": ref,
        }
        desc = v.optional(description, "description", ref)
        if desc is not None:
            if len(desc) > 100:
                raise v.fail("description", "description must be at most 100 characters.", ref)
            body["description"] = desc
        return await self._call(
            RequestSpec("POST", "/api/v1/payouts", "idempotent", body=body, reference=ref,
                        check_hint="payouts.list(), or retry payouts.create with the same reference"),
            Payout,
        )

    async def retrieve(self, id: str) -> Payout:
        return await self._call(RequestSpec("GET", f"/api/v1/payouts/{v.path(id, 'id')}", "read"), Payout)

    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[Payout]:
        return self._list("/api/v1/payouts", Payout, page, size)

    async def authorize(self, id: str, code: str) -> Payout:
        """Authorizes a payout with the 6-digit code. Never retried automatically: on ``outcome_unknown``, call
        :meth:`retrieve` to see whether it moved past ``AWAITING_AUTHORIZATION``."""
        return await self._call(
            RequestSpec("POST", f"/api/v1/payouts/{v.path(id, 'id')}/authorize", "unsafe", body={"code": v.code(code)},
                        check_hint="payouts.retrieve(id)"),
            Payout,
        )

    async def resend_code(self, id: str) -> Payout:
        """Sends a new authorization code. Never retried automatically."""
        return await self._call(
            RequestSpec("POST", f"/api/v1/payouts/{v.path(id, 'id')}/resend-code", "unsafe",
                        check_hint="payouts.retrieve(id)"),
            Payout,
        )

    async def get_wallet(self) -> PayoutWallet:
        """Your payout wallet. Its ``id`` is a valid ``source_id``."""
        return await self._call(RequestSpec("GET", "/api/v1/account/payout-wallet", "read"), PayoutWallet)


# ---------------------------------------------------------------- TrustCore


class AsyncTrustCore(_Resource):
    async def create(self, *, initiator: str, counterparty: str, amount: Amount, description: str, redirect_url: str,
               currency: str | None = None, merchant_charge: Amount | None = None,
               milestone: Mapping[str, Any] | None = None, metadata: Mapping[str, Any] | None = None,
               reference_id: str | None = None) -> TrustCoreAgreementCreated:
        """Creates a TrustCore escrow agreement.

        - Customer initiator (``cust_...``): returns a ``payment_url``; safe to retry, so the SDK retries with the
          pinned ``reference_id``.
        - Sub-wallet initiator: the sub-wallet is debited immediately. A lost response is **not** retried (a retry
          could debit twice); you get ``outcome_unknown=True`` and should call :meth:`retrieve` first.

        ``milestone`` is ``{"milestones": [{"amount": "25000", "description": "..."}, ...]}``.
        """
        ref = v.generate_reference() if reference_id is None else v.required(reference_id, "referenceId")
        init = v.required(initiator, "initiator", ref)
        body: dict[str, Any] = {
            "referenceId": ref,
            "initiator": init,
            "counterparty": v.required(counterparty, "counterparty", ref),
            "currency": v.currency(currency, ref),
            "amount": v.amount(amount, "amount", ref),
            "description": v.required(description, "description", ref),
            "redirectUrl": v.url(redirect_url, "redirectUrl", ref),
        }
        if merchant_charge is not None:
            body["merchantCharge"] = "0" if merchant_charge in ("0", Decimal(0)) else v.amount(
                merchant_charge, "merchantCharge", ref)
        if milestone is not None:
            body["milestone"] = {"milestones": v.milestones(milestone.get("milestones"), "milestone.milestones", ref)}
        meta = v.metadata(metadata, ref)
        if meta is not None:
            body["metadata"] = meta
        policy: RetryPolicy = "idempotent" if CUSTOMER_ID.match(init) else "unsafe"
        return await self._call(
            RequestSpec("POST", "/api/v1/escrow/trustcores", policy, body=body, reference=ref,
                        check_hint="trust_core.retrieve(reference_id) and your sub-wallet balance"),
            lambda d: TrustCoreAgreementCreated(with_field(d, "referenceId", ref)),
        )

    async def retrieve(self, reference: str) -> TrustCoreAgreement:
        return await self._call(RequestSpec("GET", f"/api/v1/escrow/trustcore/{v.path(reference, 'reference')}", "read"),
                          TrustCoreAgreement)

    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[TrustCoreAgreement]:
        """All your TrustCore agreements."""
        return self._list("/api/v1/escrow/trustcores/all", TrustCoreAgreement, page, size)

    def list_for_customer(self, customer_id: str, *, page: int | None = None,
                          size: int | None = None) -> AsyncPageRequest[TrustCoreAgreement]:
        """The TrustCore agreements of one customer."""
        return self._list("/api/v1/escrow/trustcores", TrustCoreAgreement, page, size,
                          {"customerId": v.required(customer_id, "customerId")})

    async def complete(self, reference: str) -> TrustCoreDisbursement:
        """Pays the escrowed funds to the counterparty. Never retried automatically: on ``outcome_unknown``, check
        ``payout_status`` with :meth:`retrieve`."""
        return await self._call(
            RequestSpec("PUT", f"/api/v1/escrow/trustcore/{v.path(reference, 'reference')}/complete", "unsafe",
                        reference=reference, outcome_unknown_on_5xx=True,
                        check_hint="trust_core.retrieve(reference) (payout_status)"),
            TrustCoreDisbursement,
        )

    async def refund(self, reference: str) -> TrustCoreDisbursement:
        """Refunds the escrowed funds to the initiator. Never retried automatically: on ``outcome_unknown``, check
        ``refund_status`` with :meth:`retrieve`."""
        return await self._call(
            RequestSpec("PUT", f"/api/v1/escrow/trustcore/{v.path(reference, 'reference')}/refund", "unsafe",
                        reference=reference, outcome_unknown_on_5xx=True,
                        check_hint="trust_core.retrieve(reference) (refund_status)"),
            TrustCoreDisbursement,
        )

    async def list_milestones(self, reference: str) -> builtins.list[TrustCoreMilestone]:
        return await self._call(
            RequestSpec("GET", f"/api/v1/escrow/trustcore/{v.path(reference, 'reference')}/milestones", "read"),
            lambda d: [TrustCoreMilestone(x) for x in (d or [])],
        )

    async def release_milestone(self, reference: str, milestone_id: str) -> TrustCoreMilestoneRelease:
        """Releases one milestone. Never retried automatically. On ``outcome_unknown``, do not release again until
        you have confirmed the payment did not land: a ``PENDING`` milestone does not prove it was not paid."""
        return await self._call(
            RequestSpec(
                "PUT",
                f"/api/v1/escrow/trustcore/{v.path(reference, 'reference')}/milestones/"
                f"{v.path(milestone_id, 'milestoneId')}/release",
                "unsafe",
                reference=reference,
                outcome_unknown_codes=TRUSTCORE_RELEASE_UNCONFIRMED,
                check_hint="trust_core.list_milestones(reference) and the receiver's account "
                "(a PENDING milestone does not prove it was not paid)",
            ),
            TrustCoreMilestoneRelease,
        )


# ---------------------------------------------------------------- TrustVault


class AsyncTrustVault(_Resource):
    async def create(self, *, customer_id: str, amount: Amount, type: str, fee_payer: str, description: str,
               redirect_url: str, currency: str | None = None, milestone: Mapping[str, Any] | None = None,
               metadata: Mapping[str, Any] | None = None, reference_id: str | None = None) -> TrustVaultAgreementCreated:
        """Creates a TrustVault agreement. Safe to retry: the same ``reference_id`` returns the same agreement.

        ``type`` is ``ONETIME`` or ``MILESTONE``; ``fee_payer`` is ``SENDER`` or ``RECEIVER``. For milestones pass
        ``milestone={"milestone_type": "amount" | "percentage", "milestones": [{"amount": "40"}, ...]}``.
        """
        ref = v.generate_reference() if reference_id is None else v.required(reference_id, "referenceId")
        body: dict[str, Any] = {
            "referenceId": ref,
            "customerId": v.required(customer_id, "customerId", ref),
            "currency": v.currency(currency, ref),
            "amount": v.amount(amount, "amount", ref),
            "type": v.required(type, "type", ref),
            "feePayer": v.required(fee_payer, "feePayer", ref),
            "description": v.required(description, "description", ref),
            "redirectUrl": v.url(redirect_url, "redirectUrl", ref),
        }
        if milestone is not None:
            mtype = milestone.get("milestone_type", milestone.get("milestoneType"))
            body["milestone"] = {
                "milestoneType": v.required(mtype, "milestone.milestoneType", ref),
                "milestones": v.milestones(milestone.get("milestones"), "milestone.milestones", ref),
            }
        meta = v.metadata(metadata, ref)
        if meta is not None:
            body["metadata"] = meta
        return await self._call(
            RequestSpec("POST", "/api/v1/escrow/trustvault/agreement", "idempotent", body=body, reference=ref,
                        check_hint="trust_vault.retrieve(reference_id)"),
            lambda d: TrustVaultAgreementCreated(with_field(d, "referenceId", ref)),
        )

    async def retrieve(self, reference: str) -> TrustVaultAgreement:
        """Retrieves an agreement by its ``reference`` or your ``reference_id``."""
        return await self._call(
            RequestSpec("GET", f"/api/v1/escrow/trustvault/agreement/{v.path(reference, 'reference')}", "read"),
            TrustVaultAgreement,
        )

    def list(self, *, page: int | None = None, size: int | None = None) -> AsyncPageRequest[TrustVaultAgreement]:
        return self._list("/api/v1/escrow/trustvault/agreements", TrustVaultAgreement, page, size)

    async def request_release_code(self, reference: str) -> TrustVaultReleaseCode:
        """Sends the customer a code to approve releasing the whole agreement. Never retried automatically."""
        return await self._call(
            RequestSpec("PUT", f"/api/v1/escrow/trustvault/agreement/{v.path(reference, 'reference')}/release/auth",
                        "unsafe", reference=reference, check_hint="with the customer whether a code arrived"),
            TrustVaultReleaseCode,
        )

    async def release(self, reference: str, code: str) -> TrustVaultRelease:
        """Releases the agreement with the customer's code. Never retried automatically."""
        return await self._call(
            RequestSpec("PUT", f"/api/v1/escrow/trustvault/agreement/{v.path(reference, 'reference')}/release",
                        "unsafe", body={"code": v.code(code)}, reference=reference,
                        outcome_unknown_codes=TRUSTVAULT_RELEASE_UNCONFIRMED,
                        check_hint="trust_vault.retrieve(reference)"),
            TrustVaultRelease,
        )

    async def request_milestone_release_code(self, reference: str, milestone_id: str) -> TrustVaultReleaseCode:
        """Sends the customer a code to approve releasing one milestone. Never retried automatically."""
        return await self._call(
            RequestSpec(
                "PUT",
                f"/api/v1/escrow/trustvault/agreement/{v.path(reference, 'reference')}/milestones/"
                f"{v.path(milestone_id, 'milestoneId')}/release/auth",
                "unsafe", reference=reference, check_hint="with the customer whether a code arrived",
            ),
            TrustVaultReleaseCode,
        )

    async def release_milestone(self, reference: str, milestone_id: str, code: str) -> TrustVaultRelease:
        """Releases one milestone with the customer's code. Never retried automatically."""
        return await self._call(
            RequestSpec(
                "PUT",
                f"/api/v1/escrow/trustvault/agreement/{v.path(reference, 'reference')}/milestones/"
                f"{v.path(milestone_id, 'milestoneId')}/release",
                "unsafe", body={"code": v.code(code)}, reference=reference,
                outcome_unknown_codes=TRUSTVAULT_RELEASE_UNCONFIRMED,
                check_hint="trust_vault.retrieve(reference)",
            ),
            TrustVaultRelease,
        )


__all__ = [
    "AsyncBanks",
    "AsyncCollections",
    "AsyncCustomers",
    "AsyncPayments",
    "AsyncPayoutAccounts",
    "AsyncPayouts",
    "AsyncSubWallets",
    "AsyncTransactions",
    "AsyncTrustCore",
    "AsyncTrustVault",
]

