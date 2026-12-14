"""Freeze the original catalog and WebP files once, then verify every replay."""
import concurrent.futures
import hashlib
import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "data"

def download(url, target):
    if target.exists():
        return
    temp = target.with_suffix(".part")
    subprocess.run(["curl", "-fsSL", "--max-time", "35", "--retry", "3", url, "-o", str(temp)], check=True)
    temp.replace(target)

def photo(recipe):
    path = DATA / "images" / (str(recipe["id"]) + ".webp")
    download(recipe["image"], path)
    assert path.read_bytes()[8:12] == b"WEBP", path
    return path

def freeze():
    (DATA / "images").mkdir(parents=True, exist_ok=True)
    source = DATA / "recipes.json"
    download("https://dummyjson.com/recipes?limit=50", source)
    recipes = json.loads(source.read_text())["recipes"]
    assert [r["id"] for r in recipes] == list(range(1, 51))
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        files = [source] + list(pool.map(photo, recipes))
    hashes = {str(f.relative_to(DATA)): hashlib.sha256(f.read_bytes()).hexdigest() for f in files}
    manifest = ROOT / "sha256.json"
    if manifest.exists() and hashes != json.loads(manifest.read_text()):
        raise ValueError("Fixture hashes changed. Restore the frozen snapshot before comparing.")
    manifest.write_text(json.dumps(hashes, indent=2) + "\n")
    print(len(files), "files verified", sum(f.stat().st_size for f in files), "bytes")

if __name__ == "__main__":
    freeze()
