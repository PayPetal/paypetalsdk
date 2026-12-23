<?php

declare(strict_types=1);

namespace PayPetal\Resource;

use PayPetal\Internal\RequestSpec;
use PayPetal\Internal\Validate as V;
use PayPetal\Model\TrustVaultAgreement;
use PayPetal\Model\TrustVaultAgreementCreated;
use PayPetal\Model\TrustVaultRelease;
use PayPetal\Model\TrustVaultReleaseCode;
use PayPetal\Page;

final class TrustVault extends AbstractResource
{
    /** The release is being confirmed: funds may have moved. */
    private const RELEASE_UNCONFIRMED = ['the_release_is_being_confirmed_contact_support_if_it_doesn_t_reflect_shortly'];

    /**
     * Creates a TrustVault agreement. Safe to retry: the same `referenceId` returns the same agreement.
     *
     * `type` is `ONETIME` or `MILESTONE`; `feePayer` is `SENDER` or `RECEIVER`. For milestones pass
     * `'milestone' => ['milestoneType' => 'amount'|'percentage', 'milestones' => [['amount' => '40'], ...]]`.
     *
     * @param array{customerId: string, amount: string, type: string, feePayer: string, description: string, redirectUrl: string, currency?: string, milestone?: array{milestoneType: string, milestones: list<array{amount: string, description?: string}>}, metadata?: array<string, mixed>, referenceId?: string} $params
     */
    public function create(array $params): TrustVaultAgreementCreated
    {
        $ref = ($params['referenceId'] ?? null) === null ? V::generateReference() : V::required($params['referenceId'], 'referenceId');
        V::keys($params, ['customerId', 'amount', 'type', 'feePayer', 'description', 'redirectUrl', 'currency', 'milestone', 'metadata', 'referenceId'], $ref);
        $body = [
            'referenceId' => $ref,
            'customerId' => V::required($params['customerId'] ?? null, 'customerId', $ref),
            'currency' => V::currency($params['currency'] ?? null, $ref),
            'amount' => V::amount($params['amount'] ?? null, 'amount', $ref),
            'type' => V::required($params['type'] ?? null, 'type', $ref),
            'feePayer' => V::required($params['feePayer'] ?? null, 'feePayer', $ref),
            'description' => V::required($params['description'] ?? null, 'description', $ref),
            'redirectUrl' => V::url($params['redirectUrl'] ?? null, 'redirectUrl', $ref),
        ];
        if (($params['milestone'] ?? null) !== null) {
            $m = is_array($params['milestone']) ? $params['milestone'] : [];
            $body['milestone'] = [
                'milestoneType' => V::required($m['milestoneType'] ?? null, 'milestone.milestoneType', $ref),
                'milestones' => V::milestones($m['milestones'] ?? null, 'milestone.milestones', $ref),
            ];
        }
        $meta = V::metadata($params['metadata'] ?? null, $ref);
        if ($meta !== null) {
            $body['metadata'] = $meta;
        }

        return $this->call(
            new RequestSpec('POST', '/api/v1/escrow/trustvault/agreement', 'idempotent', body: $body, reference: $ref, checkHint: '$client->trustVault->retrieve($referenceId)'),
            self::wrap(TrustVaultAgreementCreated::class, 'referenceId', $ref),
        );
    }

    /** Retrieves an agreement by its `reference` or your `referenceId`. */
    public function retrieve(string $reference): TrustVaultAgreement
    {
        return $this->call(new RequestSpec('GET', '/api/v1/escrow/trustvault/agreement/' . V::path($reference, 'reference'), 'read'), self::wrap(TrustVaultAgreement::class));
    }

    /**
     * @param array{page?: int, size?: int} $params
     *
     * @return Page<TrustVaultAgreement>
     */
    public function list(array $params = []): Page
    {
        return $this->listPage('/api/v1/escrow/trustvault/agreements', TrustVaultAgreement::class, $params);
    }

    /** Sends the customer a code to approve releasing the whole agreement. Never retried automatically. */
    public function requestReleaseCode(string $reference): TrustVaultReleaseCode
    {
        return $this->call(
            new RequestSpec('PUT', self::base($reference) . '/release/auth', 'unsafe', reference: $reference, checkHint: 'with the customer whether a code arrived'),
            self::wrap(TrustVaultReleaseCode::class),
        );
    }

    /** Releases the agreement with the customer's code. Never retried automatically. */
    public function release(string $reference, #[\SensitiveParameter] string $code): TrustVaultRelease
    {
        return $this->call(
            new RequestSpec('PUT', self::base($reference) . '/release', 'unsafe', body: ['code' => V::code($code)], reference: $reference, outcomeUnknownCodes: self::RELEASE_UNCONFIRMED, checkHint: '$client->trustVault->retrieve($reference)'),
            self::wrap(TrustVaultRelease::class),
        );
    }

    /** Sends the customer a code to approve releasing one milestone. Never retried automatically. */
    public function requestMilestoneReleaseCode(string $reference, string $milestoneId): TrustVaultReleaseCode
    {
        return $this->call(
            new RequestSpec('PUT', self::base($reference) . '/milestones/' . V::path($milestoneId, 'milestoneId') . '/release/auth', 'unsafe', reference: $reference, checkHint: 'with the customer whether a code arrived'),
            self::wrap(TrustVaultReleaseCode::class),
        );
    }

    /** Releases one milestone with the customer's code. Never retried automatically. */
    public function releaseMilestone(string $reference, string $milestoneId, #[\SensitiveParameter] string $code): TrustVaultRelease
    {
        return $this->call(
            new RequestSpec('PUT', self::base($reference) . '/milestones/' . V::path($milestoneId, 'milestoneId') . '/release', 'unsafe', body: ['code' => V::code($code)], reference: $reference, outcomeUnknownCodes: self::RELEASE_UNCONFIRMED, checkHint: '$client->trustVault->retrieve($reference)'),
            self::wrap(TrustVaultRelease::class),
        );
    }

    private static function base(string $reference): string
    {
        return '/api/v1/escrow/trustvault/agreement/' . V::path($reference, 'reference');
    }
}
