// Quickstart: create a payment link in the sandbox.
//   PAYPETAL_APP_ID=... PAYPETAL_SECRET_KEY=... node --experimental-strip-types examples/quickstart.ts
import { PayPetal, PayPetalError } from 'paypetal';

const paypetal = new PayPetal({ environment: 'sandbox' }); // credentials from PAYPETAL_APP_ID / PAYPETAL_SECRET_KEY

try {
  const link = await paypetal.payments.create({
    amount: '2500.00',
    description: 'Order #1001',
    redirectUrl: 'https://shop.example.com/orders/1001',
    metadata: { orderId: '1001' },
  });
  console.log('Send the customer to:', link.paymentUrl);
  console.log('Store this reference with the order:', link.reference);

  const txn = await paypetal.transactions.retrieve(link.reference);
  console.log('Status:', txn.status, 'Amount:', txn.amount);
} catch (err) {
  if (err instanceof PayPetalError) {
    console.error(`${err.name} [${err.code}] ${err.message}`, err.reference ? `(reference ${err.reference})` : '');
  } else {
    throw err;
  }
}
