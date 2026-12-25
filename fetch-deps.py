from pathlib import Path
import hashlib
import json
import urllib.request

root = Path(__file__).resolve().parent
folder = root / 'deps'
folder.mkdir(exist_ok=True)
for filename, spec in json.loads((root / 'dependencies.json').read_text(encoding='utf-8')).items():
    path = folder / filename
    if path.exists():
        payload = path.read_bytes()
    else:
        req = urllib.request.Request(spec['url'], headers={'User-Agent': 'org-player-controller (build)'})
        with urllib.request.urlopen(req, timeout=90) as response:
            payload = response.read()
    if hashlib.sha512(payload).hexdigest() != spec['sha512']:
        raise ValueError('SHA-512 mismatch: ' + filename)
    if not path.exists():
        path.write_bytes(payload)
    print('Verified', filename)
