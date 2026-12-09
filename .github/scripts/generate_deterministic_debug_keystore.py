#!/usr/bin/env python3
"""
Generates a 100% deterministic Android debug PKCS12 keystore (RSA-2048 + X.509 v3)
seeded from a stable identifier (e.g. GitHub repository slug).

Why:
- AI Studio strips debug.keystore / debug.keystore.base64 when exporting to GitHub.
- Running `keytool -genkeypair` on a fresh CI runner creates a NEW random RSA key on
  every build, causing Android to reject APK upgrades with "App not installed".
- This script produces the EXACT SAME RSA-2048 key and bit-for-bit identical X.509
  certificate (same SHA-256 fingerprint) across every CI run forever, using only
  Python 3's standard library + `openssl pkcs12 -export`.
"""

import base64
import hashlib
import os
import subprocess
import sys
import tempfile


def der_len(length: int) -> bytes:
    if length < 0x80:
        return bytes([length])
    encoded = length.to_bytes((length.bit_length() + 7) // 8, "big")
    return bytes([0x80 | len(encoded)]) + encoded


def der_tlv(tag: int, content: bytes) -> bytes:
    return bytes([tag]) + der_len(len(content)) + content


def der_int(value: int) -> bytes:
    if value == 0:
        return der_tlv(0x02, b"\x00")
    raw = value.to_bytes((value.bit_length() + 7) // 8, "big")
    if raw[0] & 0x80:
        raw = b"\x00" + raw
    return der_tlv(0x02, raw)


def der_seq(items: list[bytes]) -> bytes:
    return der_tlv(0x30, b"".join(items))


def der_set(items: list[bytes]) -> bytes:
    return der_tlv(0x31, b"".join(items))


def der_bit_string(data: bytes) -> bytes:
    return der_tlv(0x03, b"\x00" + data)


def der_oid(oid: str) -> bytes:
    parts = [int(p) for p in oid.split(".")]
    out = bytearray([40 * parts[0] + parts[1]])
    for p in parts[2:]:
        if p == 0:
            out.append(0)
        else:
            chunks = []
            while p > 0:
                chunks.append(p & 0x7F)
                p >>= 7
            for i in range(len(chunks) - 1, -1, -1):
                out.append(chunks[i] | (0x80 if i > 0 else 0))
    return der_tlv(0x06, bytes(out))


class DeterministicStream:
    def __init__(self, seed: bytes):
        self._seed = seed
        self._counter = 0
        self._buf = b""

    def read(self, n: int) -> bytes:
        while len(self._buf) < n:
            block = hashlib.sha256(self._seed + self._counter.to_bytes(8, "big")).digest()
            self._counter += 1
            self._buf += block
        out = self._buf[:n]
        self._buf = self._buf[n:]
        return out

    def randbelow(self, upper: int) -> int:
        nbytes = (upper.bit_length() + 7) // 8
        while True:
            val = int.from_bytes(self.read(nbytes), "big")
            if val < upper:
                return val


SMALL_PRIMES = [
    3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53, 59, 61, 67,
    71, 73, 79, 83, 89, 97, 101, 103, 107, 109, 113, 127, 131, 137, 139,
    149, 151, 157, 163, 167, 173, 179, 181, 191, 193, 197, 199, 211, 223,
    227, 229, 233, 239, 241, 251, 257, 263, 269, 271, 277, 281, 283, 293,
]


def is_probable_prime(n: int, rng: DeterministicStream, rounds: int = 32) -> bool:
    if n < 2:
        return False
    for p in SMALL_PRIMES:
        if n == p:
            return True
        if n % p == 0:
            return False
    d = n - 1
    s = 0
    while d % 2 == 0:
        d //= 2
        s += 1
    for _ in range(rounds):
        a = 2 + rng.randbelow(n - 3)
        x = pow(a, d, n)
        if x == 1 or x == n - 1:
            continue
        for _ in range(s - 1):
            x = pow(x, 2, n)
            if x == n - 1:
                break
        else:
            return False
    return True


def generate_prime(bits: int, e: int, rng: DeterministicStream) -> int:
    nbytes = bits // 8
    while True:
        raw = bytearray(rng.read(nbytes))
        raw[0] |= 0xC0  # ensure exact bit length and strong product
        raw[-1] |= 0x01  # ensure odd
        cand = int.from_bytes(raw, "big")
        if (cand - 1) % e == 0:
            continue
        if is_probable_prime(cand, rng):
            return cand


def to_pem(label: str, der: bytes) -> bytes:
    b64 = base64.encodebytes(der).decode("ascii")
    return f"-----BEGIN {label}-----\n{b64}-----END {label}-----\n".encode("ascii")


def build_deterministic_keystore(seed_text: str, out_keystore: str) -> None:
    e = 65537
    rng = DeterministicStream(hashlib.sha256(seed_text.encode("utf-8")).digest())

    p = generate_prime(1024, e, rng)
    q = generate_prime(1024, e, rng)
    while p == q:
        q = generate_prime(1024, e, rng)
    if p < q:
        p, q = q, p

    n = p * q
    phi = (p - 1) * (q - 1)
    d = pow(e, -1, phi)
    dp = d % (p - 1)
    dq = d % (q - 1)
    qi = pow(q, -1, p)

    # PKCS#1 RSAPrivateKey DER
    priv_der = der_seq([
        der_int(0),
        der_int(n),
        der_int(e),
        der_int(d),
        der_int(p),
        der_int(q),
        der_int(dp),
        der_int(dq),
        der_int(qi),
    ])

    # SubjectPublicKeyInfo DER
    rsa_pub_der = der_seq([der_int(n), der_int(e)])
    rsa_alg_id = der_seq([der_oid("1.2.840.113549.1.1.1"), b"\x05\x00"])
    spki_der = der_seq([rsa_alg_id, der_bit_string(rsa_pub_der)])

    # sha256WithRSAEncryption AlgorithmIdentifier
    sig_alg_id = der_seq([der_oid("1.2.840.113549.1.1.11"), b"\x05\x00"])

    # Fixed DN: CN=SmartPhoto Finder CI Debug, O=SmartPhotoFinder
    rdn_cn = der_set([der_seq([der_oid("2.5.4.3"), der_tlv(0x0C, b"SmartPhoto Finder CI Debug")])])
    rdn_o = der_set([der_seq([der_oid("2.5.4.10"), der_tlv(0x0C, b"SmartPhotoFinder")])])
    name_der = der_seq([rdn_cn, rdn_o])

    # Fixed 30-year validity (2025-01-01 to 2055-01-01) so DER bytes never drift
    validity_der = der_seq([
        der_tlv(0x17, b"250101000000Z"),      # UTCTime
        der_tlv(0x18, b"20550101000000Z"),    # GeneralizedTime (>= 2050 per RFC 5280)
    ])

    # X.509 v3 TBSCertificate
    tbs_der = der_seq([
        der_tlv(0xA0, der_int(2)),  # version = v3 (2)
        der_int(1),                 # fixed serial number
        sig_alg_id,
        name_der,
        validity_der,
        name_der,
        spki_der,
    ])

    # Deterministic PKCS#1 v1.5 SHA-256 signature (no random nonce)
    digest = hashlib.sha256(tbs_der).digest()
    digest_info = bytes.fromhex("3031300d060960864801650304020105000420") + digest
    k = 256  # 2048 bits
    ps_len = k - len(digest_info) - 3
    em = b"\x00\x01" + (b"\xff" * ps_len) + b"\x00" + digest_info
    sig_int = pow(int.from_bytes(em, "big"), d, n)
    sig_bytes = sig_int.to_bytes(k, "big")

    cert_der = der_seq([
        tbs_der,
        sig_alg_id,
        der_bit_string(sig_bytes),
    ])

    cert_sha256 = hashlib.sha256(cert_der).hexdigest().upper()

    with tempfile.TemporaryDirectory() as tmpdir:
        key_path = os.path.join(tmpdir, "key.pem")
        cert_path = os.path.join(tmpdir, "cert.pem")
        with open(key_path, "wb") as f:
            f.write(to_pem("RSA PRIVATE KEY", priv_der))
        with open(cert_path, "wb") as f:
            f.write(to_pem("CERTIFICATE", cert_der))

        subprocess.run(
            [
                "openssl",
                "pkcs12",
                "-export",
                "-in",
                cert_path,
                "-inkey",
                key_path,
                "-name",
                "androiddebugkey",
                "-passout",
                "pass:android",
                "-out",
                out_keystore,
            ],
            check=True,
        )

    print(f"Generated deterministic CI debug keystore at {out_keystore}")
    print(f"Deterministic certificate SHA-256: {cert_sha256}")


def main() -> None:
    if len(sys.argv) != 3:
        print(f"Usage: {sys.argv[0]} <seed_string> <output_keystore_path>", file=sys.stderr)
        sys.exit(1)
    build_deterministic_keystore(sys.argv[1], sys.argv[2])


if __name__ == "__main__":
    main()
