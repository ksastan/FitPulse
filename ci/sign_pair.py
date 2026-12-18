"""Sign two release APKs. Run only on a trusted runner, outside Gradle."""
import base64
import hashlib
import os
from datetime import datetime, timezone
from pathlib import Path
import re
import subprocess
import sys
import tempfile

from cryptography import x509
from cryptography.hazmat.primitives import hashes, serialization as ser
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.x509.oid import NameOID


def identity(raw):
    key = ser.load_der_private_key(raw, password=None)
    if not isinstance(key, rsa.RSAPrivateKey) or key.key_size != 3072:
        raise ValueError("Expected RSA 3072")
    # Android identifies updates by certificate bytes. Freeze all fields and
    # use deterministic RSA PKCS#1 v1.5, including across runner upgrades.
    name = x509.Name([x509.NameAttribute(NameOID.COMMON_NAME, "FitPulse")])
    cert = (x509.CertificateBuilder().subject_name(name).issuer_name(name)
            .public_key(key.public_key()).serial_number(1)
            .not_valid_before(datetime(2025, 1, 1, tzinfo=timezone.utc))
            .not_valid_after(datetime(2075, 1, 1, tzinfo=timezone.utc))
            .sign(key, hashes.SHA256()))
    return cert


def sign(raw, source, output, pin):
    cert = identity(raw)
    fingerprint = cert.fingerprint(hashes.SHA256()).hex()
    if pin and fingerprint != pin.strip().replace(":", "").lower():
        raise ValueError("Signing certificate differs from FITPULSE_CERT_SHA256")
    sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools/34.0.0"
    signer = sdk / "apksigner"
    version = None
    sums = []
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        private = Path(temp) / "key.pk8"
        public = Path(temp) / "cert.der"
        private.write_bytes(raw)
        public.write_bytes(cert.public_bytes(ser.Encoding.DER))
        for module, name in (("app", "FitPulse.apk"), ("wear", "FitPulse-Wear.apk")):
            apk = source / (module + ".apk")
            meta = subprocess.check_output([sdk / "aapt", "dump", "badging", apk], text=True)
            match = re.search(r"^package: name='com\.fitpulse\.app\.stable' versionCode='(\d+)'", meta)
            if not match or "application-debuggable" in meta:
                raise ValueError("Unexpected application ID or debuggable APK")
            if ("uses-feature: name='android.hardware.type.watch'" in meta) != (module == "wear"):
                raise ValueError("Incorrect APK type")
            code = int(match[1])
            if version is not None and version != code:
                raise ValueError("Inconsistent version codes")
            if os.getenv("GITHUB_RUN_NUMBER") and code != 1_000_000 + int(os.environ["GITHUB_RUN_NUMBER"]):
                raise ValueError("Incorrect version code for this run")
            version = code
            dest = output / name
            subprocess.run([signer, "sign", "--key", private, "--cert", public,
                            "--v4-signing-enabled", "false", "--out", dest, apk], check=True)
            info = subprocess.check_output([signer, "verify", "--print-certs", dest], text=True)
            if re.findall(r"^Signer #\d+ certificate SHA-256 digest: (\w+)$", info, re.M) != [fingerprint]:
                raise ValueError("Unexpected APK signer")
            sums.append(f"{hashlib.sha256(dest.read_bytes()).hexdigest()}  {name}\n")
    (output / "SHA256SUMS").write_text("".join(sums))
    (output / "certificate.sha256").write_text(fingerprint + "\n")
    spki = cert.public_key().public_bytes(ser.Encoding.DER, ser.PublicFormat.SubjectPublicKeyInfo)
    print("versionCode", version, "public key SHA256", hashlib.sha256(spki).hexdigest())
    print("FITPULSE_CERT_SHA256", fingerprint)
    return fingerprint


def smoke_test(source):
    raw = rsa.generate_private_key(public_exponent=65537, key_size=3072).private_bytes(
        ser.Encoding.DER, ser.PrivateFormat.PKCS8, ser.NoEncryption())
    with tempfile.TemporaryDirectory() as temp:
        dest = Path(temp)
        pin = sign(raw, source, dest, "")
        sign(raw, source, dest, pin)
        try:
            sign(raw, source, dest, "00" * 32)
        except ValueError as exc:
            if "differs" in str(exc):
                return
            raise
        raise AssertionError("Wrong pin accepted")


if __name__ == "__main__":
    os.umask(0o077)
    secret = os.environ.pop("FITPULSE_SIGNING_KEY", "")
    if sys.argv[1:] == ["--self-test"] and not secret:
        smoke_test(Path("pairs/release"))
    elif sys.argv[1:] == [] and secret:
        sign(base64.b64decode(secret.strip(), validate=True), Path("pairs/release"),
             Path("signed"), os.environ.get("FITPULSE_CERT_SHA256", ""))
    else:
        sys.exit("Missing key or invalid signing invocation")
