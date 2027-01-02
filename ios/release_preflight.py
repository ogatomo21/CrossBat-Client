"""Draft配布の準備と公開後の再実行を、アセット上書きせずに管理する。"""
import hashlib
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path

NAMES={"CrossBat.shortcut","CrossBat-Charging.shortcut","CrossBat-Discharging.shortcut","SHA256SUMS-ios"}
def gh(*args):
    return subprocess.check_output(["gh",*args],text=True,encoding="utf-8")

def main(tag,event,phase):
    repo=os.environ["GITHUB_REPOSITORY"]
    r=json.loads(gh("release","view",tag,"--repo",repo,"--json","tagName,name,isDraft,isPrerelease,assets"))
    assert r["tagName"]==tag and not r["isPrerelease"]
    if event=="workflow_dispatch":
        assert r["isDraft"] and r["name"]=="CrossBat "+tag
    else:
        assert not r["isDraft"]
    assets={a["name"]:a for a in r["assets"] if a["name"] in NAMES}
    if not assets:
        # Combined new releases must have all platform assets before publication.
        if event=="release" and not tag.endswith("i") and tag not in {"v0.1.0","v0.1.1","0.1.0","0.1.1"}:
            raise ValueError("combined release must be fully prepared as a draft")
        return
    assert phase=="prepare" and event=="release" and set(assets)==NAMES, "existing/partial assets: refusing overwrite"
    with tempfile.TemporaryDirectory() as tmp:
        for name in sorted(NAMES):
            gh("release","download",tag,"--repo",repo,"--pattern",name,"--dir",tmp)
            raw=(Path(tmp)/name).read_bytes()
            assert assets[name]["size"]==len(raw)
            assert assets[name]["digest"]=="sha256:"+hashlib.sha256(raw).hexdigest()
            if name.endswith(".shortcut"): assert raw[:4]==b"AEA1"
        manifest={}
        for line in (Path(tmp)/"SHA256SUMS-ios").read_text().splitlines():
            digest,name=line.split()
            assert name not in manifest and name in NAMES-{"SHA256SUMS-ios"}
            manifest[name]=digest
        assert set(manifest)==NAMES-{"SHA256SUMS-ios"}
        for name,digest in manifest.items():
            assert hashlib.sha256((Path(tmp)/name).read_bytes()).hexdigest()==digest
    with open(os.environ["GITHUB_OUTPUT"],"a",encoding="utf-8") as out:
        out.write("selected=false\n")
    print("Published iOS assets already complete; verified all digests, no rebuild/overwrite")

if __name__=="__main__":
    main(*sys.argv[1:])
