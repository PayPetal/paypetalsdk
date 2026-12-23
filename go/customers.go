package paypetal

import (
	"context"
	"iter"
)

// CustomerService manages customers: client.Customers.
type CustomerService struct{ service }

// Create creates a customer. It is not retried after a timeout or server error: a lost response
// returns an error with OutcomeUnknown set; list your customers before trying again.
func (s *CustomerService) Create(ctx context.Context, params *CustomerCreateParams, opts ...CallOption) (*Customer, error) {
	if params == nil {
		params = &CustomerCreateParams{}
	}
	body := map[string]any{}
	for _, f := range []struct{ name, value string }{
		{"fullname", params.Fullname}, {"email", params.Email}, {"phoneNumber", params.PhoneNumber}} {
		v, err := required(f.value, f.name, "")
		if err != nil {
			return nil, err
		}
		body[f.name] = v
	}
	return object[Customer](ctx, s.service, &requestSpec{method: "POST", path: "/api/v1/customer",
		policy: policyUnsafe, body: body, checkHint: "client.Customers.List"}, opts)
}

// Retrieve gets a customer by id.
func (s *CustomerService) Retrieve(ctx context.Context, customerID string, opts ...CallOption) (*Customer, error) {
	id, err := pathSegment(customerID, "customerId")
	if err != nil {
		return nil, err
	}
	return object[Customer](ctx, s.service, &requestSpec{method: "GET", path: "/api/v1/customer/" + id,
		policy: policyRead}, opts)
}

// Update changes only the fields that are set. It is not retried automatically.
func (s *CustomerService) Update(ctx context.Context, customerID string, params *CustomerUpdateParams,
	opts ...CallOption) (*Customer, error) {
	id, err := pathSegment(customerID, "customerId")
	if err != nil {
		return nil, err
	}
	body := map[string]any{}
	if params != nil {
		if params.Fullname != nil {
			body["fullname"] = *params.Fullname
		}
		if params.Email != nil {
			body["email"] = *params.Email
		}
		if params.PhoneNumber != nil {
			body["phoneNumber"] = *params.PhoneNumber
		}
	}
	if len(body) == 0 {
		return nil, validationError("", "Pass at least one field to update.", "", "missing_parameter")
	}
	return object[Customer](ctx, s.service, &requestSpec{method: "PUT", path: "/api/v1/customer/" + id,
		policy: policyUnsafe, body: body, checkHint: "client.Customers.Retrieve"}, opts)
}

// Delete deletes a customer and returns PayPetal's confirmation message. It is not retried automatically.
func (s *CustomerService) Delete(ctx context.Context, customerID string, opts ...CallOption) (string, error) {
	id, err := pathSegment(customerID, "customerId")
	if err != nil {
		return "", err
	}
	return message(ctx, s.service, &requestSpec{method: "DELETE", path: "/api/v1/customer/" + id,
		policy: policyUnsafe, checkHint: "client.Customers.Retrieve"}, opts)
}

// List returns a page of customers. params may be nil.
func (s *CustomerService) List(ctx context.Context, params *ListParams, opts ...CallOption) (*Page[Customer], error) {
	return list[Customer](ctx, s.service, "/api/v1/customer/all", params, nil, opts)
}

// ListAutoPaging yields every customer, starting at params.Page.
func (s *CustomerService) ListAutoPaging(ctx context.Context, params *ListParams) iter.Seq2[*Customer, error] {
	return autoPage(ctx, func() (*Page[Customer], error) { return s.List(ctx, params) })
}
