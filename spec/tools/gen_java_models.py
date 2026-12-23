import os
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))  # the SDK workspace
import ast, re, sys, os
SRC = os.path.join(ROOT, "python/src/paypetal")
OUT = os.path.join(ROOT, "java/src/main/java/africa/paypetal/model")

def camel(n):
    return re.sub(r"_([a-z0-9])", lambda m: m.group(1).upper(), n)

def classes(path):
    tree = ast.parse(open(path).read())
    out = []
    for node in tree.body:
        if not isinstance(node, ast.ClassDef): continue
        bases = [b.id for b in node.bases if isinstance(b, ast.Name)]
        if not any(b in ("PayPetalObject","_EventBase") or b in names for b in bases): continue
        doc = ast.get_docstring(node)
        fields = []
        body = node.body
        for i, st in enumerate(body):
            if isinstance(st, ast.AnnAssign) and isinstance(st.target, ast.Name):
                fdoc = None
                if i+1 < len(body) and isinstance(body[i+1], ast.Expr) and isinstance(body[i+1].value, ast.Constant) and isinstance(body[i+1].value.value, str):
                    fdoc = body[i+1].value.value.strip()
                fields.append((st.target.id, ast.unparse(st.annotation), fdoc))
        out.append((node.name, bases[0], doc, fields))
        names.add(node.name)
    return out

names = {"_EventBase"}
types_cls = classes(f"{SRC}/types.py")
hook_cls = classes(f"{SRC}/webhooks.py")
allc = {c[0]: c for c in types_cls + hook_cls}
allc["_EventBase"] = ("_EventBase", "PayPetalObject", None, [("timestamp","str",None),("event","str",None),("business_id","str | None",None)])
rename = {"_EventBase": "WebhookPayload"}

def jname(n): return rename.get(n, n)

def jtype(ann):
    a = ann.replace(" | None", "").strip()
    if a == "str": return ("String", "getString({k})")
    if a == "Decimal": return ("BigDecimal", "getDecimal({k})")
    if a == "int": return ("Integer", "getInteger({k})")
    if a == "bool": return ("Boolean", "getBoolean({k})")
    if a == "Metadata": return ("Map<String, Object>", "getMap({k})")
    m = re.fullmatch(r"list\[(\w+)\]", a)
    if m: return (f"List<{jname(m.group(1))}>", f"getList({{k}}, {jname(m.group(1))}::new)")
    if a in allc: return (jname(a), f"getObject({{k}}, {jname(a)}::new)")
    if a == "Customer | str": return None
    raise SystemExit(f"unknown type {ann}")

def all_fields(n):
    c = allc[n]
    base = c[1]
    fs = all_fields(base) if base in allc else []
    return fs + [f[1-1] for f in c[3]]

DOCS = {
 "Customer": "A customer of your business.",
 "PaymentDetails": "The transaction behind a payment link.",
 "PaymentLink": "A checkout link from {@code payments().create}.",
 "VirtualAccount": "A one-time bank account the payer transfers to.",
 "CollectionAccount": "Where a collection is paid.",
 "CollectionDetails": "The transaction behind a collection.",
 "Collection": "A one-time virtual account from {@code collections().create}.",
 "Transaction": "A payment or collection.",
 "Bank": "A supported bank and its code.",
 "BankAccountResolution": "The account name behind a bank account number.",
 "SubWallet": "A sub-wallet of your business.",
 "PayoutDestination": "The bank account a payout is sent to.",
 "Payout": "A payout to a bank account. {@code status} is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED.",
 "PayoutWallet": "Your payout wallet. Its id is a valid payout {@code sourceId}.",
 "PayoutAccount": "A customer's payout bank account.",
 "TrustCoreMilestone": "A TrustCore milestone.",
 "TrustCoreAgreement": "A TrustCore escrow agreement.",
 "TrustCoreDisbursement": "A TrustCore agreement after {@code complete} or {@code refund}.",
 "TrustCoreAgreementCreated": "The result of {@code trustCore().create}.",
 "TrustCoreMilestoneRelease": "The result of releasing a TrustCore milestone.",
 "TrustVaultMilestone": "A TrustVault milestone.",
 "TrustVaultAgreement": "A TrustVault agreement.",
 "TrustVaultPaymentInfo": "How the customer funds a TrustVault agreement.",
 "TrustVaultAgreementCreated": "The result of {@code trustVault().create}.",
 "TrustVaultReleaseCode": "The result of requesting a TrustVault release code.",
 "TrustVaultRelease": "The result of a TrustVault release.",
 "TrustCorePaidMilestone": "A milestone in a {@code trustcore.payment.paid} webhook.",
 "_EventBase": "The payload of a webhook. Event-specific classes extend it; unknown events use it directly.",
}
LICENSE_HDR = "package africa.paypetal.model;\n\n"
for n, c in allc.items():
    name, base, doc, fields = c
    jn = jname(name); jb = jname(base)
    known = sorted(set(camel(f) for f in all_fields(name)))
    imports = set()
    methods = []
    for f, ann, fdoc in fields:
        k = camel(f)
        t = jtype(ann)
        getter = "get" + k[0].upper() + k[1:]
        if t is None:
            # Customer | str: an object, or a sub-wallet id string
            imports.add("java.util.Map")
            methods.append(f'''  /** The initiator when it is a customer; {{@code null}} when it is a sub-wallet id (see {{@link #{getter}Id()}}). */
  public Customer {getter}() {{
    return getObject("{k}", Customer::new);
  }}

  /** The initiator's id when the API sent it as a plain string (a sub-wallet), else {{@code null}}. */
  public String {getter}Id() {{
    return getString("{k}");
  }}
''')
            continue
        jt, expr = t
        if "BigDecimal" in jt: imports.add("java.math.BigDecimal")
        if "List<" in jt: imports.add("java.util.List")
        if "Map<" in jt: imports.add("java.util.Map")
        d = fdoc or (f"The {{@code {k}}} field." )
        d = d.replace("``", "{@code ", 1).replace("``", "}", 1) if "``" in d else d
        d = re.sub(r"``([^`]+)``", r"{@code \1}", d)
        methods.append(f'''  /** {d} */
  public {jt} {getter}() {{
    return {expr.format(k='"'+k+'"')};
  }}
''')
    imports.add("java.util.Map"); imports.add("java.util.Set")
    cdoc = doc or DOCS.get(name) or f"A {name} object."
    cdoc = re.sub(r"``([^`]+)``", r"{@code \1}", cdoc).replace("\n", "\n * ")
    src = LICENSE_HDR + "".join(f"import {i};\n" for i in sorted(imports)) + f'''
/** {cdoc} */
public class {jn} extends {jb} {{
  private static final Set<String> FIELDS =
      Set.of({", ".join('"'+k+'"' for k in known)});

  /** Wraps raw API data. The SDK creates these; you may create them in your own tests. */
  public {jn}(Map<String, ?> data) {{
    super(data);
  }}

''' + "\n".join(methods) + '''
  @Override
  protected Set<String> knownFields() {
    return FIELDS;
  }
}
'''
    open(f"{OUT}/{jn}.java", "w").write(src)
print(len(allc), "classes")
