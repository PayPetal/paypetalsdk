package africa.paypetal.examples.spring;

import africa.paypetal.Environment;
import africa.paypetal.PayPetalClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** One client for the whole application: it is thread-safe and caches the access token. */
@Configuration
public class PayPetalConfig {
  @Bean
  public PayPetalClient payPetalClient(
      @Value("${paypetal.environment}") String environment,
      @Value("${paypetal.app-id}") String appId,
      @Value("${paypetal.secret-key}") String secretKey,
      @Value("${paypetal.webhook-secret}") String webhookSecret) {
    return PayPetalClient.builder()
        .environment(environment) // "sandbox" or "production"
        .appId(appId)
        .secretKey(secretKey)
        .webhookSecret(webhookSecret)
        .build();
  }
}
