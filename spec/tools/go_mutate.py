import subprocess, sys, shutil, os
root = sys.argv[1]
muts = [
 ("unsafe retried after timeout", "requester.go", "if (!mayHaveRun || spec.policy != policyUnsafe) && retries", "if retries"),
 ("3 decimals accepted", "validate.go", r"`^\d+(\.\d{1,2})?$`", r"`^\d+(\.\d{1,3})?$`"),
 ("zero accepted", "validate.go", 'if strings.Trim(value, "0.") == "" {', 'if false {'),
 ("milestone id dropped from dedupe", "webhook/webhook.go", "parts = append(parts, mid)", "_ = mid"),
 ("special outcome codes ignored", "requester.go", "special := (code != \"\" && contains(spec.outcomeUnknownCodes, code))", "special := false && (code != \"\" && contains(spec.outcomeUnknownCodes, code))"),
 ("no early renewal", "token.go", "m.clock.Now().Before(t.ExpiresAt.Add(-renewBefore))", "m.clock.Now().Before(t.ExpiresAt)"),
 ("scrub disabled", "requester.go", 's = strings.ReplaceAll(s, secret, "[REDACTED]")', '_ = secret'),
 ("auth header logged", "requester.go", 'all := append([]slog.Attr{slog.String("method", spec.method), slog.String("path", spec.path)}, attrs...)', 'all := append([]slog.Attr{slog.String("method", spec.method), slog.String("path", spec.path), slog.Any("cfg", r.cfg.secrets())}, attrs...)'),
 ("page dedupe off", "page.go", "if seen[id] {", "if false && seen[id] {"),
 ("slash not escaped", "validate.go", "c == '-' || c == '.' || c == '_' || c == '~' {", "c == '-' || c == '.' || c == '_' || c == '~' || c == '/' {"),
 ("retry-after ignored", "requester.go", "delay = time.Duration(ra) * time.Second", "_ = ra"),
 ("only last secret counts", "webhook/webhook.go", "if hmac.Equal(m.Sum(nil), given) {\n\t\t\tok = true\n\t\t}", "ok = hmac.Equal(m.Sum(nil), given)"),
 ("money not decoded", "internal/jsonx/decode.go", "fv.SetString(s)", "_ = s"),
 ("401 relogin off", "requester.go", "if res.status == http.StatusUnauthorized && !spec.noAuth && token != nil && !reauthed {", "if false {"),
 ("subwallet trustcore retried", "escrow.go", "pol := policyUnsafe", "pol := policyIdempotent"),
 ("currency not checked", "validate.go", 'if value == "" || value == NGN {', 'if true {'),
 ("501 retried", "requester.go", "&& res.status != 501", ""),
 ("tolerance ignored", "webhook/webhook.go", "if opts.Tolerance > 0 {", "if false {"),
 ("page 0 allowed", "validate.go", "if *p.Page < 1 {", "if *p.Page < 0 {"),
 ("login 4xx not auth", "requester.go", "kind = KindAuthentication\n\t}\n\tif !ok", "\n\t}\n\tif !ok"),
 ("caller ctx not checked", "requester.go", "\t\tif ctx.Err() != nil {\n\t\t\treturn nil, r.callerDoneError(spec, ctx, lastMayHaveRun)\n\t\t}\n", ""),
 ("exponent cap removed", "internal/jsonx/jsonx.go", "if exp > maxExpand {", "if false {"),
 ("redirects followed", "transport.go", "http.ErrUseLastResponse", "nil"),
 ("initiator id not set", "webhook/webhook.go", "e.InitiatorID, _ = data[\"initiator\"].(string)\n\t\tev.Data = e\n\tcase TrustCoreMilestoneReleased", "ev.Data = e\n\tcase TrustCoreMilestoneReleased"),
]
caught = 0
for name, f, old, new in muts:
    p = os.path.join(root, f)
    src = open(p).read()
    if old not in src:
        print("MISSING PATTERN:", name); continue
    open(p, "w").write(src.replace(old, new, 1))
    try:
        r = subprocess.run(["go", "test", "./..."], cwd=root, capture_output=True, text=True, timeout=300)
        ok = r.returncode != 0
        caught += ok
        print(("CAUGHT  " if ok else "SURVIVED"), name)
    finally:
        open(p, "w").write(src)
print(f"{caught}/{len(muts)} caught")
