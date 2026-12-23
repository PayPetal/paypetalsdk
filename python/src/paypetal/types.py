"""Response objects.

Money fields are :class:`~decimal.Decimal`. Status-like fields are plain ``str`` so a new value never
breaks your code. Every object also keeps fields this SDK version does not know.
"""

from __future__ import annotations

from decimal import Decimal
from typing import Any

from ._object import PayPetalObject

__all__ = [
    "Bank",
    "BankAccountResolution",
    "Collection",
    "CollectionAccount",
    "CollectionDetails",
    "Customer",
    "PaymentDetails",
    "PaymentLink",
    "Payout",
    "PayoutAccount",
    "PayoutDestination",
    "PayoutWallet",
    "SubWallet",
    "Transaction",
    "TrustCoreAgreement",
    "TrustCoreAgreementCreated",
    "TrustCoreDisbursement",
    "TrustCoreMilestone",
    "TrustCoreMilestoneRelease",
    "TrustVaultAgreement",
    "TrustVaultAgreementCreated",
    "TrustVaultMilestone",
    "TrustVaultPaymentInfo",
    "TrustVaultRelease",
    "TrustVaultReleaseCode",
    "VirtualAccount",
]

Metadata = dict[str, Any]


class Customer(PayPetalObject):
    customer_id: str
    fullname: str
    email: str
    phone_number: str
    created_at: str


# ---------------------------------------------------------------- payments, collections, transactions


class PaymentDetails(PayPetalObject):
    business_id: str | None
    transaction_id: str
    reference: str
    currency: str
    amount: Decimal
    fee: Decimal
    total_amount: Decimal
    status: str
    description: str
    redirect_url: str | None
    metadata: Metadata | None
    payer: str | None


class PaymentLink(PayPetalObject):
    payment_url: str
    """Send your customer here to pay."""
    data: PaymentDetails
    reference: str
    """The reference used for this call (yours, or the one the SDK generated)."""


class VirtualAccount(PayPetalObject):
    reference: str
    currency: str
    amount: Decimal
    description: str
    account_name: str
    account_number: str
    bank: str


class CollectionAccount(PayPetalObject):
    destination_account_id: str | None
    destination: bool
    account: VirtualAccount


class CollectionDetails(PayPetalObject):
    transaction_id: str
    reference: str
    currency: str
    amount: Decimal
    fee: Decimal
    total_amount: Decimal
    status: str
    description: str
    metadata: Metadata | None


class Collection(PayPetalObject):
    account: CollectionAccount
    data: CollectionDetails
    reference: str
    """The reference used for this call."""


class Transaction(PayPetalObject):
    transaction_id: str
    reference: str
    currency: str
    amount: Decimal
    fee: Decimal
    other_fee: Decimal | None
    total_amount: Decimal
    status: str
    completed: str | None
    payer: str | None
    operation_type: str | None
    payment_method: str | None
    payment_type: str | None
    description: str | None
    metadata: Metadata | None
    created_at: str | None


# ---------------------------------------------------------------- banks and sub-wallets


class Bank(PayPetalObject):
    name: str
    code: str
    logo_url: str | None


class BankAccountResolution(PayPetalObject):
    account_name: str
    account_number: str
    bank_code: str
    bank_name: str
    bank_logo: str | None


class SubWallet(PayPetalObject):
    id: str
    record_id: str
    name: str
    currency: str
    account_balance: Decimal
    bank_name: str
    account_number: str
    account_name: str


# ---------------------------------------------------------------- payouts


class PayoutDestination(PayPetalObject):
    bank_code: str
    bank_name: str
    account_number: str
    account_name: str


class Payout(PayPetalObject):
    id: str
    reference: str
    status: str
    """AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED."""
    source_type: str
    source_id: str
    amount: Decimal
    fee: Decimal
    stamp_duty: Decimal
    total_debit: Decimal
    currency: str
    destination: PayoutDestination
    description: str | None
    authorization_required: bool
    authorization_code_expires_at: str | None
    refunded: bool | None
    failure_code: str | None
    failure_reason: str | None
    created_at: str
    authorized_at: str | None
    completed_at: str | None


class PayoutWallet(PayPetalObject):
    id: str
    balance: Decimal
    currency: str


class PayoutAccount(PayPetalObject):
    account_name: str
    account_number: str
    bank_name: str
    bank_code: str
    customer: Customer
    created_at: str | None
    updated_at: str | None


# ---------------------------------------------------------------- TrustCore


class TrustCoreMilestone(PayPetalObject):
    id: str
    description: str | None
    amount: Decimal
    sequence: int
    status: str
    created_at: str | None
    updated_at: str | None


class TrustCoreAgreement(PayPetalObject):
    reference: str
    transaction_id: str | None
    currency: str
    amount: Decimal
    merchant_charge_amount: Decimal | None
    description: str | None
    payer_customer: Customer | None
    receiver_customer: Customer | None
    status: str
    fee_payer: str | None
    metadata: Metadata | None
    redirect_url: str | None
    payout_status: str | None
    refund_status: str | None
    milestones: list[TrustCoreMilestone] | None
    created_at: str | None


class TrustCoreDisbursement(TrustCoreAgreement):
    payout_amount: Decimal | None
    refund_amount: Decimal | None
    merchant_charge_refunded: Decimal | None


class TrustCoreAgreementCreated(PayPetalObject):
    payment_url: str | None
    """Checkout link for a customer-funded agreement; ``None`` when funded from a sub-wallet."""
    data: Transaction
    reference_id: str
    """The reference used for this call."""


class TrustCoreMilestoneRelease(PayPetalObject):
    milestone: TrustCoreMilestone
    agreement_completed: bool


# ---------------------------------------------------------------- TrustVault


class TrustVaultMilestone(PayPetalObject):
    id: str
    milestone_type: str | None
    description: str | None
    amount: Decimal
    status: str
    created_at: str | None
    updated_at: str | None


class TrustVaultAgreement(PayPetalObject):
    idempotency_key: str
    reference: str
    currency: str
    amount: Decimal
    fee: Decimal | None
    description: str | None
    type: str
    fee_payer: str | None
    status: str
    customer: Customer | None
    redirect_url: str | None
    assigned: bool | None
    milestones: list[TrustVaultMilestone] | None
    metadata: Metadata | None
    released_amount: Decimal | None
    created_at: str | None


class TrustVaultPaymentInfo(PayPetalObject):
    payment_url: str
    currency: str
    amount: Decimal
    fee: Decimal
    total_amount: Decimal


class TrustVaultAgreementCreated(PayPetalObject):
    payment_info: TrustVaultPaymentInfo
    agreement: TrustVaultAgreement
    reference_id: str
    """The reference used for this call."""


class TrustVaultReleaseCode(PayPetalObject):
    message: str | None
    release_amount: Decimal | None
    milestone_id: str | None


class TrustVaultRelease(PayPetalObject):
    reference: str
    idempotency_key: str | None
    status: str
    amount: Decimal
    released_now: Decimal | None
    released_amount: Decimal | None
    remaining_amount: Decimal | None
    milestone_id: str | None
    milestones: list[TrustVaultMilestone] | None
