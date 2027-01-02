"""正規化済み公開テンプレートだけをShortcuty公式APIに送る。"""
import hashlib
import plistlib
import sys
import urllib.request
from pathlib import Path
from validate_normalized import validate

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self,*args,**kwargs):
        return None

src,dst=map(Path,sys.argv[1:3])
assert src.resolve()!=dst.resolve()
data=src.read_bytes()
assert 0<len(data)<4_000_000
validate(plistlib.loads(data),sys.argv[3])
req=urllib.request.Request("https://sign.shortcuty.app/api/v1/sign",data=data,method="POST",
    headers={"Content-Type":"application/octet-stream","X-Filename":dst.name})
with urllib.request.build_opener(NoRedirect()).open(req,timeout=120) as res:
    assert res.status==200 and res.headers.get_content_type()=="application/octet-stream"
    signed=res.read(4_000_001)
    assert signed[:4]==b"AEA1" and len(signed)<=4_000_000
    assert res.headers.get("X-Shortcut-Input-SHA256")==hashlib.sha256(data).hexdigest()
    assert res.headers.get("X-Shortcut-Signed-SHA256")==hashlib.sha256(signed).hexdigest()
    assert res.headers.get("X-Shortcut-Signing-Mode")=="anyone"
dst.parent.mkdir(parents=True,exist_ok=True)
dst.write_bytes(signed)
print(dst.name, "input and signed SHA-256 verified", hashlib.sha256(signed).hexdigest())
