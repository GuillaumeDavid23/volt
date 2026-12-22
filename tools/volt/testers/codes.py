"""Secrets of the tester programme: invitation codes, device keys, admin passwords and TOTP (standard library only)."""

import base64
import hashlib
import hmac
import secrets
import struct
import time
import unicodedata

# Crockford base 32: no I, L, O, U, so a code read aloud or typed from paper has one spelling.
ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
RECOVERY_CHARS = 20  # 100 bits: it opens a profile on its own
CODE_CHARS = 12  # 60 bits: guessing is hopeless even without the rate limit
_LETTERS = str.maketrans({"œ": "oe", "æ": "ae", "ø": "o", "ł": "l", "đ": "d", "ı": "i"})
_FIX = str.maketrans({"I": "1", "L": "1", "O": "0"})

SCRYPT_N, SCRYPT_R, SCRYPT_P = 2 ** 15, 8, 1
TOTP_STEP_S = 30


def new_code(chars=CODE_CHARS):
    return "".join(secrets.choice(ALPHABET) for _ in range(chars))


def show_code(code):
    return "-".join(code[i:i + 4] for i in range(0, len(code), 4))


def normalize_code(text, chars=CODE_CHARS):
    """The code as stored, from what a person typed or pasted; None when it cannot be one."""
    if not isinstance(text, str) or len(text) > 64:
        return None
    code = "".join(c for c in text.upper() if c not in " -\t\n").translate(_FIX)
    return code if len(code) == chars and all(c in ALPHABET for c in code) else None


def username_key(name):
    """What makes two user names the same (« Zoé », « zoe », « z.o.e »), or None when it is not one."""
    if not isinstance(name, str) or not 3 <= len(name) <= 20:
        return None
    if not all(c in "._-" or c in "0123456789" or (c <= "\u024f" and c.isalpha()) for c in name):
        return None  # Latin letters only: no look-alike of another alphabet
    if sum(c not in "._-" for c in name) < 3:
        return None
    plain = unicodedata.normalize("NFKD", name.casefold()).translate(_LETTERS)
    return "".join(c for c in plain if c not in "._-" and not unicodedata.combining(c))


def digest(secret):
    """Codes and keys are random and long: a plain SHA-256 is enough, and keeps the download check fast."""
    return hashlib.sha256(secret.encode("utf-8")).hexdigest()


def new_key(prefix):
    return "%s_%s" % (prefix, secrets.token_urlsafe(32))


# ---- administrator ------------------------------------------------------------------------------------------------
def hash_password(password):
    salt = secrets.token_bytes(16)
    return "%s$%s" % (salt.hex(), _scrypt(password, salt).hex())


def check_password(password, stored):
    salt, _, want = stored.partition("$")
    return hmac.compare_digest(_scrypt(password, bytes.fromhex(salt)).hex(), want)


def _scrypt(password, salt):
    return hashlib.scrypt(password.encode("utf-8"), salt=salt, n=SCRYPT_N, r=SCRYPT_R, p=SCRYPT_P,
                          maxmem=128 * SCRYPT_N * SCRYPT_R * 2, dklen=32)


def new_totp_secret():
    return base64.b32encode(secrets.token_bytes(20)).decode()


def totp(secret, step):
    mac = hmac.new(base64.b32decode(secret), struct.pack(">Q", step), hashlib.sha1).digest()
    at = mac[-1] & 0x0F
    return "%06d" % ((struct.unpack(">I", mac[at:at + 4])[0] & 0x7FFFFFFF) % 1000000)


def totp_step(secret, given, last_step, now=None):
    """The time step [given] is valid for, or None. A step at or before [last_step] was already used."""
    current = int((time.time() if now is None else now) // TOTP_STEP_S)
    given = "".join(c for c in str(given) if c.isdigit())
    for step in (current, current - 1, current + 1):
        if step > last_step and hmac.compare_digest(totp(secret, step), given):
            return step
    return None
