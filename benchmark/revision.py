"""Resolve a committed version or an explicitly selected local app source tree."""
import hashlib
import subprocess
from pathlib import Path

def revision(root, ref):
    if ref == "worktree":
        app = root.parent / "app"
        digest = hashlib.sha256()
        for path in [app / "build.gradle.kts", *sorted((app / "src/main").rglob("*"))]:
            if path.is_file():
                digest.update(str(path.relative_to(app)).encode() + b"\0")
                digest.update(hashlib.sha256(path.read_bytes()).digest())
        return "wt-" + digest.hexdigest()
    return subprocess.check_output(["git","rev-parse","--verify",ref+"^{commit}"],cwd=root,text=True).strip()

def package(sha):
    # Different test IDs allow interleaving two compiled versions without reinstalling.
    return "ru.mos.food.perf.v" + sha.replace("-", "")[:12]
