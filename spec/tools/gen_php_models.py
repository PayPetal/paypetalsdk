import re, sys, pathlib
py = pathlib.Path(sys.argv[1]); out = pathlib.Path(sys.argv[2])
src = (py / "types.py").read_text() + "\n" + (py / "webhooks.py").read_text()
classes = {}
order = []
for m in re.finditer(r'^class (\w+)\((\w+)\):\n((?:    .*\n|\n)*)', src, re.M):
    name, base, body = m.groups()
    if base not in ("PayPetalObject",) and base not in classes and base != "_EventBase":
        if base not in classes: continue
    body = re.sub(r'"""[\s\S]*?"""', '', body)
    fields = []
    for fm in re.finditer(r'^    (\w+): (.+)$', body, re.M):
        if fm.group(1).startswith('_'): continue
        fields.append((fm.group(1), fm.group(2).strip()))
    classes[name] = (base, fields); order.append(name)
def camel(s): return re.sub(r'_([a-z0-9])', lambda m: m.group(1).upper(), s)
def all_fields(n):
    base, f = classes[n]
    return (all_fields(base) if base in classes else []) + f
known = set(classes) - {"_EventBase"}
def php_type(t):
    parts = [p.strip() for p in t.split('|')]
    out = []
    for p in parts:
        lm = re.match(r'list\[(\w+)\]', p)
        if lm: out.append(f"list<{lm.group(1)}>"); continue
        out.append({"str": "string", "Decimal": "string", "int": "int", "bool": "bool", "None": "null",
                    "Metadata": "array<string, mixed>", "Any": "mixed"}.get(p, p))
    return "|".join(out)
def nested(t):
    for p in [p.strip() for p in t.split('|')]:
        lm = re.match(r'list\[(\w+)\]', p)
        if lm and lm.group(1) in known: return f"[{lm.group(1)}::class]"
        if p in known: return f"{p}::class"
    return None
docs = {"Customer": "A customer.", "Payout": "A payout. `status` is AWAITING_AUTHORIZATION, PROCESSING, SUCCESSFUL, FAILED or EXPIRED."}
for n in order:
    if n == "_EventBase": continue
    fields = all_fields(n)
    props = []
    for f, t in fields:
        money = " Decimal string." if "Decimal" in t else ""
        props.append(f" * @property-read {php_type(t)} ${camel(f)}{money}")
    nest = [(camel(f), nested(t)) for f, t in fields if nested(t)]
    nest_src = ""
    if nest:
        nest_src = "    protected const NESTED = [\n" + "".join(f"        '{k}' => {v},\n" for k, v in nest) + "    ];\n"
    body = nest_src if nest_src else ""
    doc = docs.get(n, f"{re.sub(r'(?<!^)(?=[A-Z])', ' ', n)} returned by the API." if not n.endswith("Event") else "Webhook payload.")
    (out / f"{n}.php").write_text(f"""<?php

declare(strict_types=1);

namespace PayPetal\\Model;

use PayPetal\\PayPetalObject;

/**
 * {doc}
 *
{chr(10).join(props)}
 */
class {n} extends PayPetalObject
{{
{body}}}
""")
print(len(order) - 1, "classes")
