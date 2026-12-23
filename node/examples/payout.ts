// Send a payout and authorize it with the code PayPetal sends to the business owner.
import { ConnectionError, PayPetal, PayPetalError } from 'paypetal';

const paypetal = new PayPetal({ environment: 'sandbox' });

const wallet = await paypetal.payouts.getWallet();
const account = await paypetal.banks.resolveAccount({ accountNumber: '0123456789', bankCode: '000013' });
console.log(`Paying ${account.accountName} at ${account.bankName}`);

// Persist your own reference BEFORE calling, so you can safely retry after a crash.
const reference = `vendor-payout-${Date.now()}`;
const payout = await paypetal.payouts.create({
  sourceId: wallet.id,
  amount: '15000.00',
  bankCode: account.bankCode,
  accountNumber: account.accountNumber,
  description: 'Vendor settlement',
  reference,
});

if (payout.status === 'AWAITING_AUTHORIZATION') {
  const code = process.argv[2] ?? ''; // the 6-digit code sent to the business owner
  try {
    const authorized = await paypetal.payouts.authorize(payout.id, code);
    console.log('Payout is now', authorized.status);
  } catch (err) {
    if (err instanceof PayPetalError && err.outcomeUnknown) {
      // Never retry authorize blindly: check where the payout is first.
      const current = await paypetal.payouts.retrieve(payout.id);
      console.log('Authorization outcome was unknown; payout is', current.status);
    } else if (err instanceof ConnectionError) {
      console.error('Could not reach PayPetal; nothing was sent:', err.message);
    } else {
      throw err;
    }
  }
}
