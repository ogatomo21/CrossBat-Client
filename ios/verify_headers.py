import hashlib,sys
from pathlib import Path
u,s,h=map(Path,sys.argv[1:])
headers={}
for line in h.read_text(encoding='iso8859-1').splitlines():
 if ':' in line:
  k,v=line.split(':',1);headers[k.lower()]=v.strip()
assert headers.get('x-shortcut-signed-format')=='AEA1'
assert headers.get('x-shortcut-signing-mode')=='anyone'
assert headers.get('x-shortcut-input-sha256')==hashlib.sha256(u.read_bytes()).hexdigest()
assert headers.get('x-shortcut-signed-sha256')==hashlib.sha256(s.read_bytes()).hexdigest()
assert s.read_bytes().startswith(b'AEA1') and s.stat().st_size<4_000_000
print('Signing response fingerprints matched')
