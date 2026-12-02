from pathlib import Path


PROJECT_DIR = Path(__file__).resolve().parent.parent

PRIVATE_KEY_PATH = PROJECT_DIR / "keys" / "private.pem"
PUBLIC_KEY_PATH = PROJECT_DIR / "keys" / "public.pem"


def load_private_key() -> str:
    return PRIVATE_KEY_PATH.read_text(encoding="utf-8")


def load_public_key() -> str:
    return PUBLIC_KEY_PATH.read_text(encoding="utf-8")