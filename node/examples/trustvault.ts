// TrustVault escrow: the customer pays into escrow and approves each release with a code.
import { PayPetal } from 'paypetal';

const paypetal = new PayPetal({ environment: 'sandbox' });

const customer = await paypetal.customers.create({
  fullname: 'Ada Example',
  email: 'ada@example.com',
  phoneNumber: '+2348000000001',
});

const { agreement, paymentInfo, referenceId } = await paypetal.trustVault.create({
  customerId: customer.customerId,
  amount: '20000',
  type: 'ONETIME',
  feePayer: 'SENDER',
  description: 'Apartment deposit',
  redirectUrl: 'https://shop.example.com/escrow/done',
});
console.log('Customer pays here:', paymentInfo.paymentUrl, '(referenceId', referenceId + ')');

// Later, once the agreement is PAID and the customer is ready to release:
await paypetal.trustVault.requestReleaseCode(agreement.reference); // the customer receives a code
const codeFromCustomer = process.argv[2] ?? '';
const release = await paypetal.trustVault.release(agreement.reference, codeFromCustomer);
console.log('Released', release.releasedNow, 'remaining', release.remainingAmount);
