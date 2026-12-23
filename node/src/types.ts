/**
 * Response and request types.
 *
 * - Money fields in responses are decimal **strings** holding the exact value sent by PayPetal
 *   (for example `"2500.5"`). Never convert them with `parseFloat` for arithmetic.
 * - Enum-like fields accept unknown values, so a new status never breaks your build or your parser.
 * - Objects can carry fields not listed here; they are kept as-is.
 */

/** A known value, or any other string PayPetal may add later. */
export type OpenEnum<T extends string> = T | (string & {});

/** Exact decimal money value from a response, e.g. `"15000"` or `"52.5"`. */
export type Money = string;

/** ISO-8601 timestamp string, e.g. `2026-11-16T09:02:11.406+00:00` or `2026-11-16T09:02:11Z`. */
export type Timestamp = string;

export type Metadata = Record<string, unknown>;

// ---------------------------------------------------------------- customers

export interface Customer {
  customerId: string;
  fullname: string;
  email: string;
  phoneNumber: string;
  createdAt: Timestamp;
  [key: string]: unknown;
}

export interface CustomerCreateParams {
  fullname: string;
  email: string;
  phoneNumber: string;
}

export interface CustomerUpdateParams {
  fullname?: string;
  email?: string;
  phoneNumber?: string;
}

// ---------------------------------------------------------------- payments, collections, transactions

export type TransactionStatus = OpenEnum<'PENDING' | 'SUCCESS' | 'FAIL' | 'REFUND' | 'CANCEL'>;

export interface PaymentCreateParams {
  /** Naira amount as a string with up to 2 decimals, e.g. `"2500.00"`. */
  amount: string;
  /** Only `"NGN"` is supported. Defaults to `"NGN"`. */
  currency?: 'NGN';
  description: string;
  /** Where PayPetal sends the customer after checkout. */
  redirectUrl: string;
  /**
   * Your unique reference (14 to 64 characters: letters, digits, `-`, `_`, `.`). Sending the same reference
   * again returns the same payment link. Generated if omitted.
   */
  reference?: string;
  metadata?: Metadata | null;
}

export interface PaymentDetails {
  businessId?: string;
  transactionId: string;
  reference: string;
  currency: string;
  amount: Money;
  fee: Money;
  totalAmount: Money;
  status: TransactionStatus;
  description: string;
  redirectUrl?: string;
  metadata?: Metadata | null;
  payer?: string | null;
  [key: string]: unknown;
}

export interface PaymentLink {
  /** Send your customer here to pay. */
  paymentUrl: string;
  data: PaymentDetails;
  /** The reference used for this call (yours, or the one the SDK generated). */
  reference: string;
  [key: string]: unknown;
}

export interface CollectionCreateParams {
  amount: string;
  currency?: 'NGN';
  description: string;
  /** Reference of one of your sub-wallets to receive the funds. */
  destinationAccountId?: string;
  reference?: string;
  metadata?: Metadata | null;
}

export interface VirtualAccount {
  reference: string;
  currency: string;
  amount: Money;
  description: string;
  accountName: string;
  accountNumber: string;
  bank: string;
  [key: string]: unknown;
}

export interface Collection {
  account: {
    destinationAccountId: string | null;
    destination: boolean;
    account: VirtualAccount;
    [key: string]: unknown;
  };
  data: {
    transactionId: string;
    reference: string;
    currency: string;
    amount: Money;
    fee: Money;
    totalAmount: Money;
    status: TransactionStatus;
    description: string;
    metadata?: Metadata | null;
    [key: string]: unknown;
  };
  /** The reference used for this call. */
  reference: string;
  [key: string]: unknown;
}

export interface Transaction {
  transactionId: string;
  reference: string;
  currency: string;
  amount: Money;
  fee: Money;
  otherFee?: Money | null;
  totalAmount: Money;
  status: TransactionStatus;
  completed?: OpenEnum<'PENDING' | 'COMPLETED'>;
  payer?: string | null;
  operationType?: string;
  paymentMethod?: OpenEnum<'PENDING' | 'WALLET' | 'TRANSFER' | 'CARD' | 'SUBWALLET' | 'BNPL'>;
  paymentType?: OpenEnum<'CHECKOUT' | 'COLLECT'> | null;
  description?: string;
  metadata?: Metadata | null;
  createdAt?: Timestamp;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- banks

export interface Bank {
  name: string;
  /** 3 to 6 digit bank code. */
  code: string;
  logoUrl?: string | null;
  [key: string]: unknown;
}

export interface ResolveAccountParams {
  accountNumber: string;
  bankCode: string;
}

export interface BankAccountResolution {
  accountName: string;
  accountNumber: string;
  bankCode: string;
  bankName: string;
  bankLogo?: string | null;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- sub-wallets

export interface SubWalletCreateParams {
  name: string;
  /** Only `"NGN"` is supported. Defaults to `"NGN"`. */
  currency?: 'NGN';
  /** Your unique reference for this sub-wallet. You use it later to look the sub-wallet up. */
  reference: string;
}

export interface SubWallet {
  id: string;
  recordId: string;
  name: string;
  currency: string;
  accountBalance: Money;
  bankName: string;
  accountNumber: string;
  accountName: string;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- payouts

export type PayoutStatus = OpenEnum<'AWAITING_AUTHORIZATION' | 'PROCESSING' | 'SUCCESSFUL' | 'FAILED' | 'EXPIRED'>;

export interface PayoutCreateParams {
  /** `PAYOUT_WALLET` id or sub-wallet id to debit. */
  sourceId: string;
  amount: string;
  bankCode: string;
  accountNumber: string;
  description?: string;
  /** Your unique reference (up to 64 characters: letters, digits, `-`, `_`, `.`). Generated if omitted. */
  reference?: string;
}

export interface PayoutDestination {
  bankCode: string;
  bankName: string;
  accountNumber: string;
  accountName: string;
  [key: string]: unknown;
}

export interface Payout {
  id: string;
  reference: string;
  status: PayoutStatus;
  sourceType: OpenEnum<'PAYOUT_WALLET' | 'SUBWALLET'>;
  sourceId: string;
  amount: Money;
  fee: Money;
  stampDuty: Money;
  totalDebit: Money;
  currency: string;
  destination: PayoutDestination;
  description?: string;
  authorizationRequired: boolean;
  authorizationCodeExpiresAt?: Timestamp | null;
  refunded?: boolean;
  failureCode?: OpenEnum<'debit_failed' | 'bank_transfer_failed'> | null;
  failureReason?: string | null;
  createdAt: Timestamp;
  authorizedAt?: Timestamp | null;
  completedAt?: Timestamp | null;
  [key: string]: unknown;
}

export interface PayoutWallet {
  id: string;
  balance: Money;
  currency: string;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- payout accounts

export interface PayoutAccountParams {
  accountNumber: string;
  bankCode: string;
}

export interface PayoutAccount {
  accountName: string;
  accountNumber: string;
  bankName: string;
  bankCode: string;
  customer: Customer;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- TrustCore

export type EscrowMilestoneStatus = OpenEnum<'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'REFUNDED'>;

export interface MilestoneInput {
  /** Naira amount as a string. */
  amount: string;
  description?: string;
}

export interface TrustCoreCreateParams {
  /** Customer id (`cust_…`) or sub-wallet id paying into escrow. */
  initiator: string;
  /** Customer id receiving the funds. */
  counterparty: string;
  currency?: 'NGN';
  amount: string;
  /** Your fee on top, as a decimal string. */
  merchantCharge?: string | null;
  description: string;
  redirectUrl: string;
  /** Staged release. Milestone amounts must add up to `amount`. */
  milestone?: { milestones: MilestoneInput[] } | null;
  metadata?: Metadata | null;
  /** Your unique reference. Generated if omitted. */
  referenceId?: string;
}

export interface TrustCoreMilestone {
  id: string;
  description?: string;
  amount: Money;
  sequence: number;
  status: EscrowMilestoneStatus;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
  [key: string]: unknown;
}

export interface TrustCoreAgreement {
  reference: string;
  transactionId?: string;
  currency: string;
  amount: Money;
  merchantChargeAmount?: Money;
  description?: string;
  payerCustomer?: Customer | null;
  receiverCustomer?: Customer;
  status: OpenEnum<'ONGOING' | 'COMPLETED'>;
  feePayer?: OpenEnum<'CUSTOMER' | 'MERCHANT'>;
  metadata?: Metadata | null;
  redirectUrl?: string;
  payoutStatus?: OpenEnum<'NONE' | 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED' | 'REFUNDED'>;
  refundStatus?: OpenEnum<'NONE' | 'PENDING' | 'PROCESSING' | 'COMPLETED' | 'FAILED'>;
  milestones?: TrustCoreMilestone[];
  createdAt?: Timestamp;
  [key: string]: unknown;
}

export interface TrustCoreAgreementCreated {
  /** Checkout link for a customer-funded agreement; `null` when funded from a sub-wallet. */
  paymentUrl: string | null;
  data: Transaction;
  /** The reference used for this call. */
  referenceId: string;
  [key: string]: unknown;
}

export interface TrustCoreDisbursement extends TrustCoreAgreement {
  payoutAmount?: Money;
  refundAmount?: Money;
  merchantChargeRefunded?: Money;
}

export interface TrustCoreMilestoneRelease {
  milestone: TrustCoreMilestone;
  agreementCompleted: boolean;
  [key: string]: unknown;
}

// ---------------------------------------------------------------- TrustVault

export interface TrustVaultCreateParams {
  customerId: string;
  currency?: 'NGN';
  amount: string;
  type: OpenEnum<'ONETIME' | 'MILESTONE'>;
  feePayer: OpenEnum<'SENDER' | 'RECEIVER'>;
  description: string;
  redirectUrl: string;
  /** Required when `type` is `MILESTONE`; omit for `ONETIME`. */
  milestone?: { milestoneType: OpenEnum<'amount' | 'percentage'>; milestones: MilestoneInput[] } | null;
  metadata?: Metadata | null;
  /** Your unique reference (idempotency key). Generated if omitted. */
  referenceId?: string;
}

export interface TrustVaultMilestone {
  id: string;
  milestoneType?: string | null;
  description?: string;
  amount: Money;
  status: EscrowMilestoneStatus;
  createdAt?: Timestamp;
  updatedAt?: Timestamp;
  [key: string]: unknown;
}

export interface TrustVaultAgreement {
  idempotencyKey: string;
  reference: string;
  currency: string;
  amount: Money;
  fee?: Money;
  description?: string;
  type: OpenEnum<'ONETIME' | 'MILESTONE'>;
  feePayer?: OpenEnum<'SENDER' | 'RECEIVER'>;
  status: OpenEnum<'CREATED' | 'PAID' | 'COMPLETED'>;
  customer?: Customer;
  redirectUrl?: string;
  assigned?: boolean;
  milestones?: TrustVaultMilestone[];
  metadata?: Metadata | null;
  releasedAmount?: Money | null;
  createdAt?: Timestamp;
  [key: string]: unknown;
}

export interface TrustVaultAgreementCreated {
  paymentInfo: {
    paymentUrl: string;
    currency: string;
    amount: Money;
    fee: Money;
    totalAmount: Money;
    [key: string]: unknown;
  };
  agreement: TrustVaultAgreement;
  /** The reference used for this call. */
  referenceId: string;
  [key: string]: unknown;
}

export interface TrustVaultReleaseCode {
  message?: string;
  releaseAmount?: Money;
  milestoneId?: string;
  [key: string]: unknown;
}

export interface TrustVaultRelease {
  reference: string;
  idempotencyKey?: string;
  status: OpenEnum<'CREATED' | 'PAID' | 'COMPLETED'>;
  amount: Money;
  releasedNow?: Money;
  releasedAmount?: Money;
  remainingAmount?: Money;
  milestoneId?: string;
  milestones?: TrustVaultMilestone[];
  [key: string]: unknown;
}
