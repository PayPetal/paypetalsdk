import os
ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", ".."))  # the SDK workspace
import subprocess, shutil, re, os
os.chdir(os.path.join(ROOT, "java"))
B="src/main/java/africa/paypetal/"
M=[
 ("unsafe retried after timeout", B+"Requester.java", "if ((!mayHaveRun || spec.policy != RequestSpec.Policy.UNSAFE) && retries", "if ((true) && retries"),
 ("no re-login", B+"Requester.java", "token != null && !reauthed)", "token != null && false)"),
 ("Retry-After ignored", B+"Requester.java", "ra != null ? ra * 1000L : backoffMillis(retries)", "backoffMillis(retries)"),
 ("idempotent 5xx not retried", B+"Requester.java", "&& spec.policy != RequestSpec.Policy.UNSAFE\n          && retries", "&& spec.policy == RequestSpec.Policy.READ\n          && retries"),
 ("floats for money", B+"Json.java", "          return d;\n        }\n      case VALUE_TRUE", "          return d.doubleValue();\n        }\n      case VALUE_TRUE"),
 ("no scrubbing", B+"Requester.java", 'out = out.replace(s, "[REDACTED]");', "out = out;"),
 ("sub-wallet TrustCore retried", B+"TrustCoreService.java", "RequestSpec.Policy.IDEMPOTENT : RequestSpec.Policy.UNSAFE", "RequestSpec.Policy.IDEMPOTENT : RequestSpec.Policy.IDEMPOTENT"),
 ("dedupe ignores milestone", B+"Webhook.java", 'name.contains(".milestone.")', "false"),
 ("token never cached", B+"TokenManager.java", "return t != null\n", "return false && t != null\n"),
 ("outcome-unknown codes ignored", B+"Requester.java", "(code != null && spec.outcomeUnknownCodes.contains(code))", "false"),
 ("signature not constant/any secret", B+"Webhook.java", "ok |= MessageDigest.isEqual(hmac(s, body), given);", "ok = MessageDigest.isEqual(hmac(s, body), given);"),
]
env=dict(os.environ, JAVA_HOME="/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home")
for name, f, old, new in M:
    src=open(f).read()
    assert src.count(old)==1, (name, src.count(old))
    shutil.copy(f, "/tmp/ppsdk-gen/backup.java")
    open(f,"w").write(src.replace(old,new))
    try:
        out=subprocess.run(["./mvnw","-B","test","-Dtest=FixturesTest"],capture_output=True,text=True,env=env).stdout
    finally:
        shutil.copy("/tmp/ppsdk-gen/backup.java", f)
    m=re.findall(r"Tests run: (\d+), Failures: (\d+), Errors: (\d+)", out)
    print(f"{name}: {m[-1] if m else 'COMPILE/OTHER FAILURE'}")
