from config import get_setting
from pathlib import Path


PROJECT_DIR = Path(__file__).resolve().parent.parent

PRIVATE_KEY_PATH = PROJECT_DIR / "keys" / "private.pem"
PUBLIC_KEY_PATH = PROJECT_DIR / "keys" / "public.pem"


def load_private_key() -> str:
    path = Path(get_setting("USER_JWT_PRIVATE_KEY_PATH", str(PRIVATE_KEY_PATH)))
    return path.read_text(encoding="utf-8")


def load_public_key() -> str:
    path = Path(get_setting("USER_JWT_PUBLIC_KEY_PATH", str(PUBLIC_KEY_PATH)))
    return path.read_text(encoding="utf-8")
