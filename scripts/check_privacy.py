"""Reject high-risk tracked files and common credentials without printing matches."""
import re
import subprocess
import sys
from pathlib import Path

forbidden = re.compile(
    r"(^|/)(\.env[^/]*|local\.properties|secrets\.properties|patient-data|backups|exports|captures|private)(/|$)"
    r"|\.(db(-wal|-shm|-journal)?|sqlite3?(-wal|-shm)?|shd|bak|jks|keystore|key|pem|p12|log|"
    r"csv|xlsx?|docx?|pdf|zip|png|jpe?g|heic|webp|dcm|apk|aab)$", re.I
)
tokens = re.compile(
    rb"-----BEGIN (?:[A-Z0-9]+ )?PRIVATE KEY-----|(?:sk-|gh[pousr]_|github_pat_|AIza)[a-zA-Z0-9_-]{20,}"
    rb"|(?i:authorization:\s*bearer\s+)[A-Za-z0-9._-]{12,}"
)
files = subprocess.check_output(["git", "ls-files", "-z"]).decode().split("\0")
bad = 0
for name in filter(None, files):
    path = Path(name)
    if forbidden.search(name) or path.is_symlink() or tokens.search(path.read_bytes()):
        bad += 1
if bad:
    sys.exit(f"Privacy check blocked {bad} file(s). Review locally without uploading contents.")
print(f"Checked {len(files) - 1} tracked files. No blocked paths or credential patterns found.")
