import os
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))  # the SDK workspace
import ast, re, subprocess
SRC = os.path.join(ROOT, "python/src/paypetal")
OUT = os.path.join(ROOT, "go")
INIT = {"id":"ID","url":"URL"}
def camel(n): return re.sub(r"_([a-z0-9])", lambda m: m.group(1).upper(), n)
def goname(n):
    parts = n.split("_")
    return "".join(INIT.get(p, p[:1].upper()+p[1:]) for p in parts)

def classes(path, names):
    tree = ast.parse(open(path).read()); out=[]
    for node in tree.body:
        if not isinstance(node, ast.ClassDef): continue
        bases=[b.id for b in node.bases if isinstance(b, ast.Name)]
        if not any(b in ("PayPetalObject","_EventBase") or b in names for b in bases): continue
        doc=ast.get_docstring(node); fields=[]
        for i,st in enumerate(node.body):
            if isinstance(st, ast.AnnAssign) and isinstance(st.target, ast.Name):
                fdoc=None
                nx=node.body[i+1] if i+1<len(node.body) else None
                if isinstance(nx, ast.Expr) and isinstance(nx.value, ast.Constant) and isinstance(nx.value.value,str): fdoc=nx.value.value.strip()
                fields.append((st.target.id, ast.unparse(st.annotation), fdoc))
        out.append((node.name, bases[0], doc, fields)); names.add(node.name)
    return out

names={"_EventBase"}
types_cls = classes(f"{SRC}/types.py", names)
hook_cls = classes(f"{SRC}/webhooks.py", names)
root_names = {c[0] for c in types_cls}

DOCS = {
 "Customer": "a customer of your business.",
 "PaymentDetails": "the transaction behind a payment link.",
 "PaymentLink": "a checkout link from Payments.Create.",
 "VirtualAccount": "a one-time bank account the payer transfers to.",
 "CollectionAccount": "where a collection is paid.",
 "CollectionDetails": "the transaction behind a collection.",
 "Collection": "a one-time virtual account from Collections.Create.",
 "Transaction": "a payment or collection.",
 "Bank": "a supported bank and its code.",
 "BankAccountResolution": "the account name behind a bank account number.",
 "SubWallet": "a sub-wallet of your business.",
 "PayoutDestination": "the bank account a payout is sent to.",
 "Payout": "a payout to a bank account. Status is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED.",
 "PayoutWallet": "your payout wallet. Its ID is a valid payout SourceID.",
 "PayoutAccount": "a customer's payout bank account.",
 "TrustCoreMilestone": "a TrustCore milestone.",
 "TrustCoreAgreement": "a TrustCore escrow agreement.",
 "TrustCoreDisbursement": "a TrustCore agreement after Complete or Refund.",
 "TrustCoreAgreementCreated": "the result of TrustCore.Create.",
 "TrustCoreMilestoneRelease": "the result of releasing a TrustCore milestone.",
 "TrustVaultMilestone": "a TrustVault milestone.",
 "TrustVaultAgreement": "a TrustVault agreement.",
 "TrustVaultPaymentInfo": "how the customer funds a TrustVault agreement.",
 "TrustVaultAgreementCreated": "the result of TrustVault.Create.",
 "TrustVaultReleaseCode": "the result of requesting a TrustVault release code.",
 "TrustVaultRelease": "the result of a TrustVault release.",
 "TrustCorePaidMilestone": "a milestone in a trustcore.payment.paid webhook.",
 "_EventBase": "the fields every webhook payload has. Event-specific types embed it; unknown events use it directly.",
 "PaymentCompletedEvent": "the payload of payment.completed.",
 "TrustVaultMilestoneSummary": "a milestone in a TrustVault webhook.",
}

def gotype(ann, pkg):
    a = ann.replace(" | None","").strip()
    pref = "" if pkg=="root" else "paypetal."
    if a=="str": return "string"
    if a=="Decimal": return "string"
    if a=="int": return "int"
    if a=="bool": return "bool"
    if a=="Metadata": return "map[string]any"
    m=re.fullmatch(r"list\[(\w+)\]", a)
    if m:
        n=m.group(1); return "[]*" + (pref if n in root_names else "") + n
    if a in root_names: return "*"+pref+a
    if a in names: return "*"+a
    if a=="Customer | str": return None
    raise SystemExit(ann)

def clean(d):
    return re.sub(r"``([^`]+)``", r"\1", d).replace(":meth:","").replace("`","").replace("; None when", "; empty when")

def render(cls, pkg, embed_map):
    name, base, doc, fields = cls
    gn = "Payload" if name=="_EventBase" else name
    lines=[]
    if name in DOCS:
        d = DOCS[name]
    elif doc:
        d = "the payload of " + clean(doc)
    else:
        d = f"a {name}."
    lines.append(f"// {gn} is {d}".replace("\n","\n// "))
    lines.append(f"type {gn} struct {{")
    if base in ("PayPetalObject",):
        pass
    elif base == "_EventBase":
        lines.append("\tPayload")
    else:
        lines.append(f"\t{base}")
    for f, ann, fdoc in fields:
        k=camel(f); t=gotype(ann, pkg)
        if fdoc: lines.append(f"\t// {clean(fdoc)}")
        if t is None:
            lines.append(f'\t// Initiator is set when the initiator is a customer; InitiatorID when it is a sub-wallet id.')
            lines.append(f'\tInitiator *paypetal.Customer `json:"{k}"`')
            lines.append(f'\tInitiatorID string `json:"-"` // set from {k} when it is a string')
            continue
        money = ann.replace(" | None","")=="Decimal"
        cmt = " // exact decimal" if money else ""
        lines.append(f'\t{goname(f)} {t} `json:"{k}"`{cmt}')
    if base=="PayPetalObject" and name!="_EventBase":
        lines.append("\t// Raw holds every field as sent, including ones this SDK version does not know.")
        lines.append("\t// Numbers are exact decimal strings (int64 for counters and sequence numbers).")
        lines.append('\tRaw map[string]any `json:"-"`')
    if name=="_EventBase":
        lines.append("\t// Raw holds every field as sent, including ones this SDK version does not know.")
        lines.append('\tRaw map[string]any `json:"-"`')
    lines.append("}")
    return "\n".join(lines)

hdr = "// Code generated from the PayPetal API reference types. DO NOT EDIT by hand.\n\n"
root = hdr + "package paypetal\n\n" + "\n\n".join(render(c,"root",{}) for c in types_cls) + "\n"
open(f"{OUT}/models.go","w").write(root)
base = ("_EventBase","PayPetalObject","The fields every webhook payload has. Event-specific types embed it; unknown events use it directly.",
        [("timestamp","str",None),("event","str",None),("business_id","str | None",None)])
hk = hdr + "package webhook\n\nimport paypetal \"github.com/PayPetal/paypetal-go\"\n\n" + "\n\n".join(render(c,"hook",{}) for c in hook_cls) + "\n"
open(f"{OUT}/webhook/events.go","w").write(hk)
subprocess.run(["gofmt","-w",f"{OUT}/models.go",f"{OUT}/webhook/events.go"],check=True)
print("ok")
