"""Add the Memo client key before sideload signing. The original CI archive stays intact.

Set MEMO_PUBLISHABLE_KEY locally, then run configure-memo-ipa.py INPUT.ipa OUTPUT.ipa.
The key will be readable by anyone who has the IPA. Never use a server credential.
"""
import argparse
import hashlib
import os
from pathlib import Path
import plistlib
import re
import zipfile


def configure(source: Path, destination: Path, key: str) -> None:
    if not re.fullmatch(r"sb_publishable_[A-Za-z0-9_-]+", key):
        raise ValueError("Set MEMO_PUBLISHABLE_KEY to a public Supabase publishable key")
    checksum = destination.with_suffix(destination.suffix + ".sha256")
    if checksum.exists():
        raise FileExistsError(checksum)
    with zipfile.ZipFile(source) as original:
        names = original.namelist()
        if any("_CodeSignature/" in name or name.endswith(".mobileprovision") for name in names):
            raise ValueError("Use the unsigned Fitness archive before signing")
        (plist,) = [name for name in names if re.fullmatch(r"Payload/[^/]+\.app/Info\.plist", name)]
        info = plistlib.loads(original.read(plist))
        if info["CFBundleIdentifier"] != "com.yeonsik.fitness.iosproof":
            raise ValueError("Expected the Fitness iOS app")
        info["MemoPublishableKey"] = key
        with zipfile.ZipFile(destination, "x") as output:
            for entry in original.infolist():
                data = (plistlib.dumps(info, fmt=plistlib.FMT_BINARY)
                        if entry.filename == plist else original.read(entry))
                output.writestr(entry, data)
    digest = hashlib.sha256(destination.read_bytes()).hexdigest()
    checksum.write_text(f"{digest}  {destination.name}\n", encoding="ascii")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    configure(args.source, args.destination, os.environ.get("MEMO_PUBLISHABLE_KEY", "").strip())
