package africa.paypetal;

import java.util.concurrent.ThreadLocalRandom;

/** Time, sleeping and jitter, injectable for tests. */
interface SdkClock {
  /** Milliseconds since the epoch. */
  long nowMillis();

  void sleepMillis(long millis) throws InterruptedException;

  /** Uniform in [0, 1). */
  double random();

  SdkClock SYSTEM =
      new SdkClock() {
        @Override
        public long nowMillis() {
          return System.currentTimeMillis();
        }

        @Override
        public void sleepMillis(long millis) throws InterruptedException {
          if (millis > 0) {
            Thread.sleep(millis);
          }
        }

        @Override
        public double random() {
          return ThreadLocalRandom.current().nextDouble();
        }
      };
}
