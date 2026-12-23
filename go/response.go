package paypetal

// Response is the HTTP metadata of a successful call. Get it with CaptureResponse.
type Response struct {
	StatusCode   int
	Headers      map[string]string // lower-case names
	ResponseCode string
	Message      string
}

// CallOption changes one call.
type CallOption func(*callOptions)

type callOptions struct {
	response *Response
}

// CaptureResponse stores the HTTP metadata of a successful call in dst. For list calls it is the
// metadata of the first page.
//
//	var res paypetal.Response
//	customer, err := client.Customers.Retrieve(ctx, id, paypetal.CaptureResponse(&res))
func CaptureResponse(dst *Response) CallOption {
	return func(o *callOptions) { o.response = dst }
}

func capture(opts []CallOption, r *apiResult) {
	var o callOptions
	for _, opt := range opts {
		if opt != nil {
			opt(&o)
		}
	}
	if o.response != nil && r != nil {
		*o.response = Response{StatusCode: r.status, Headers: r.headers, ResponseCode: r.responseCode,
			Message: r.message}
	}
}
