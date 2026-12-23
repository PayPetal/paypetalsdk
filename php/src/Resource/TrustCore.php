<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\TrustCoreAgreement;
use PayPetal\Model\TrustCoreAgreementCreated;
use PayPetal\Model\TrustCoreDisbursement;
use PayPetal\Model\TrustCoreMilestone;
use PayPetal\Model\TrustCoreMilestoneRelease;
use PayPetal\Page;

final class TrustCore extends AbstractResource
{
    /** The server could not confirm a wallet credit: the milestone may have been paid. */
    private const RELEASE_UNCONFIRMED = ['wallet_credit_failed'];

    /**
     * Creates a TrustCore escrow agreement.
     *
     * - Customer initiator (`cust_...`): returns a `paymentUrl`. Safe to retry, so the SDK retries with the
     *   pinned `referenceId`.
     * - Sub-wallet initiator: the sub-wallet is debited immediately. A lost response is **not** retried (a retry
     *   could debit twice); you get an outcome-unknown error and should call {@see retrieve()} first.
     *
     * `milestone` is `['milestones' => [['amount' => '25000', 'description' => '...'], ...]]`.
     *
     * @param array{initiator: string, counterparty: string, amount: string, description: string, redirectUrl: string, currency?: string, merchantCharge?: string, milestone?: array{milestones: list<array{amount: string, description?: string}>}, metadata?: array<string, mixed>, referenceId?: string} $params
     */
    public function create(array $params): TrustCoreAgreementCreated
    {
        $ref = ($params['referenceId'] ?? null) === null ? V::generateReference() : V::required($params['referenceId'], 'referenceId');
        V::keys($params, ['initiator', 'counterparty', 'amount', 'description', 'redirectUrl', 'currency', 'merchantCharge', 'milestone', 'metadata', 'referenceId'], $ref);
        $initiator = V::required($params['initiator'] ?? null, 'initiator', $ref);
        $body = [
            'referenceId' => $ref,
            'initiator' => $initiator,
            'counterparty' => V::required($params['counterparty'] ?? null, 'counterparty', $ref),
            'currency' => V::currency($params['currency'] ?? null, $ref),
            'amount' => V::amount($params['amount'] ?? null, 'amount', $ref),
            'description' => V::required($params['description'] ?? null, 'description', $ref),
            'redirectUrl' => V::url($params['redirectUrl'] ?? null, 'redirectUrl', $ref),
        ];
        if (($params['merchantCharge'] ?? null) !== null) {
            $mc = $params['merchantCharge'];
            $body['merchantCharge'] = $mc === '0' ? '0' : V::amount($mc, 'merchantCharge', $ref);
        }
        if (($params['milestone'] ?? null) !== null) {
            $m = is_array($params['milestone']) ? $params['milestone'] : [];
            $body['milestone'] = ['milestones' => V::milestones($m['milestones'] ?? null, 'milestone.milestones', $ref)];
        }
        $meta = V::metadata($params['metadata'] ?? null, $ref);
        if ($meta !== null) {
            $body['metadata'] = $meta;
        }
        $policy = preg_match(V::CUSTOMER_ID, $initiator) === 1 ? 'idempotent' : 'unsafe';

        return $this->call(
            new RequestSpec('POST', '/api/v1/escrow/trustcores', $policy, body: $body, reference: $ref, checkHint: '$client->trustCore->retrieve($referenceId) and your sub-wallet balance'),
            self::wrap(TrustCoreAgreementCreated::class, 'referenceId', $ref),
        );
    }

    public function retrieve(string $reference): TrustCoreAgreement
    {
        return $this->call(new RequestSpec('GET', '/api/v1/escrow/trustcore/' . V::path($reference, 'reference'), 'read'), self::wrap(TrustCoreAgreement::class));
    }

    /**
     * All your TrustCore agreements.
     *
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<TrustCoreAgreement>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/escrow/trustcores/all', TrustCoreAgreement::class, $params);
    }

    /**
     * The TrustCore agreements of one customer.
     *
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<TrustCoreAgreement>
     */
    public function listForCustomer(string $customerId, array $params = []): Page
    {
        return $this->listPage('/api/v1/escrow/trustcores', TrustCoreAgreement::class, $params, ['customerId' => V::required($customerId, 'customerId')]);
    }

    /**
     * Pays the escrowed funds to the counterparty. Never retried automatically: on an outcome-unknown error,
     * check `payoutStatus` with {@see retrieve()}.
     */
    public function complete(string $reference): TrustCoreDisbursement
    {
        return $this->call(
            new RequestSpec('PUT', '/api/v1/escrow/trustcore/' . V::path($reference, 'reference') . '/complete', 'unsafe', reference: $reference, outcomeUnknownOn5xx: true, checkHint: '$client->trustCore->retrieve($reference) (payoutStatus)'),
            self::wrap(TrustCoreDisbursement::class),
        );
    }

    /**
     * Refunds the escrowed funds to the initiator. Never retried automatically: on an outcome-unknown error,
     * check `refundStatus` with {@see retrieve()}.
     */
    public function refund(string $reference): TrustCoreDisbursement
    {
        return $this->call(
            new RequestSpec('PUT', '/api/v1/escrow/trustcore/' . V::path($reference, 'reference') . '/refund', 'unsafe', reference: $reference, outcomeUnknownOn5xx: true, checkHint: '$client->trustCore->retrieve($reference) (refundStatus)'),
            self::wrap(TrustCoreDisbursement::class),
        );
    }

    /** @return list<TrustCoreMilestone> */
    public function listMilestones(string $reference): array
    {
        return $this->call(new RequestSpec('GET', '/api/v1/escrow/trustcore/' . V::path($reference, 'reference') . '/milestones', 'read'), self::wrapList(TrustCoreMilestone::class));
    }

    /**
     * Releases one milestone. Never retried automatically. On an outcome-unknown error, do not release again
     * until you have confirmed the payment did not land: a PENDING milestone does not prove it was not paid.
     */
    public function releaseMilestone(string $reference, string $milestoneId): TrustCoreMilestoneRelease
    {
        return $this->call(
            new RequestSpec(
                'PUT',
                '/api/v1/escrow/trustcore/' . V::path($reference, 'reference') . '/milestones/' . V::path($milestoneId, 'milestoneId') . '/release',
                'unsafe',
                reference: $reference,
                outcomeUnknownCodes: self::RELEASE_UNCONFIRMED,
                checkHint: "\$client->trustCore->listMilestones(\$reference) and the receiver's account (a PENDING milestone does not prove it was not paid)",
            ),
            self::wrap(TrustCoreMilestoneRelease::class),
        );
    }
}
