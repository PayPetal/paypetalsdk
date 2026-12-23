package africa.paypetal;

import africa.paypetal.model.Customer;
import africa.paypetal.param.CustomerCreateParams;
import africa.paypetal.param.CustomerUpdateParams;
import africa.paypetal.param.ListParams;
import java.util.Map;

/** Customers: {@code client.customers()}. */
public final class CustomerService extends Service {
  CustomerService(Requester r) {
    super(r);
  }

  /**
   * Creates a customer. Not retried automatically after a timeout or server error: a lost response
   * throws with {@code isOutcomeUnknown()}; list your customers before trying again.
   */
  public Customer create(CustomerCreateParams params) {
    return createWithResponse(params).getData();
  }

  /** {@link #create} with the HTTP response metadata. */
  public ApiResponse<Customer> createWithResponse(CustomerCreateParams params) {
    Map<String, Object> body = body();
    body.put("fullname", Validate.required(params.getFullname(), "fullname"));
    body.put("email", Validate.required(params.getEmail(), "email"));
    body.put("phoneNumber", Validate.required(params.getPhoneNumber(), "phoneNumber"));
    return call(
        RequestSpec.of("POST", "/api/v1/customer", RequestSpec.Policy.UNSAFE)
            .body(body)
            .checkHint("customers().list()")
            .build(),
        object(Customer::new));
  }

  /** Retrieves a customer by id. */
  public Customer retrieve(String customerId) {
    return retrieveWithResponse(customerId).getData();
  }

  /** {@link #retrieve} with the HTTP response metadata. */
  public ApiResponse<Customer> retrieveWithResponse(String customerId) {
    return call(
        RequestSpec.of("GET", "/api/v1/customer/" + Validate.path(customerId, "customerId"), RequestSpec.Policy.READ)
            .build(),
        object(Customer::new));
  }

  /** Changes only the fields you set. Not retried automatically. */
  public Customer update(String customerId, CustomerUpdateParams params) {
    return updateWithResponse(customerId, params).getData();
  }

  /** {@link #update} with the HTTP response metadata. */
  public ApiResponse<Customer> updateWithResponse(String customerId, CustomerUpdateParams params) {
    String path = "/api/v1/customer/" + Validate.path(customerId, "customerId");
    Map<String, Object> body = body();
    if (params.getFullname() != null) {
      body.put("fullname", params.getFullname());
    }
    if (params.getEmail() != null) {
      body.put("email", params.getEmail());
    }
    if (params.getPhoneNumber() != null) {
      body.put("phoneNumber", params.getPhoneNumber());
    }
    if (body.isEmpty()) {
      throw Validate.fail(null, "Pass at least one field to update.", null, "missing_parameter");
    }
    return call(
        RequestSpec.of("PUT", path, RequestSpec.Policy.UNSAFE)
            .body(body)
            .checkHint("customers().retrieve(customerId)")
            .build(),
        object(Customer::new));
  }

  /** Deletes a customer. Returns PayPetal's confirmation message. Not retried automatically. */
  public String delete(String customerId) {
    return deleteWithResponse(customerId).getData();
  }

  /** {@link #delete} with the HTTP response metadata. */
  public ApiResponse<String> deleteWithResponse(String customerId) {
    return call(
        RequestSpec.of("DELETE", "/api/v1/customer/" + Validate.path(customerId, "customerId"), RequestSpec.Policy.UNSAFE)
            .checkHint("customers().retrieve(customerId)")
            .build(),
        string());
  }

  /** The first page of customers. */
  public Page<Customer> list() {
    return list(null);
  }

  /** A page of customers. */
  public Page<Customer> list(ListParams params) {
    return listWithResponse(params).getData();
  }

  /** {@link #list(ListParams)} with the HTTP response metadata of the first page. */
  public ApiResponse<Page<Customer>> listWithResponse(ListParams params) {
    return list("/api/v1/customer/all", Customer::new, params);
  }
}
