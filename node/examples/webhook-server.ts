// Minimal webhook receiver using only node:http. Read the RAW body before parsing anything.
import { createServer } from 'node:http';
import { PayPetal, SignatureVerificationError } from 'paypetal';

const paypetal = new PayPetal({ environment: 'sandbox' });
const processed = new Set<string>(); // use your database in production

createServer((req, res) => {
  if (req.method !== 'POST' || req.url !== '/webhooks/paypetal') {
    res.writeHead(404).end();
    return;
  }
  const chunks: Buffer[] = [];
  let size = 0;
  req.on('data', (c: Buffer) => {
    size += c.length;
    if (size > 1_000_000) req.destroy();
    else chunks.push(c);
  });
  req.on('end', () => {
    try {
      const event = paypetal.webhooks.constructEvent(Buffer.concat(chunks), req.headers['x-paypetal-signature']);
      const key = paypetal.webhooks.dedupeKey(event);
      if (!processed.has(key)) {
        processed.add(key);
        switch (event.type) {
          case 'payment.completed':
            console.log('Paid:', event.data.reference, event.data.amount);
            break;
          case 'payout.failed':
            console.log('Payout failed:', event.data.reference, event.data.failureCode);
            break;
          default:
            console.log('Received', event.type === 'unknown' ? event.eventName : event.type);
        }
      }
      res.writeHead(200).end('ok');
    } catch (err) {
      if (err instanceof SignatureVerificationError) res.writeHead(400).end('invalid signature');
      else res.writeHead(500).end();
    }
  });
}).listen(3000);
