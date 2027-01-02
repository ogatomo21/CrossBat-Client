"""手動署名3本を未署名入力・GHA同タグビルドと照合し、成功した全ファイルのみ配布候補にする。"""
import argparse
import hashlib
import plistlib
import re
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from validate_normalized import validate

MODES={"CrossBat":"normal","CrossBat-Charging":"charging","CrossBat-Discharging":"discharging"}
IDENT=re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")

def canonical(workflow):
    """ランダムに作る既知UUIDだけ同一参照関係を保ったまま置換する。"""
    definitions={}
    def collect(value):
        if isinstance(value,dict):
            for key,item in sorted(value.items()):
                if key in ("UUID","GroupingIdentifier"):
                    assert isinstance(item,str) and IDENT.fullmatch(item)
                    norm=item.lower()
                    if norm in definitions:
                        assert key=="GroupingIdentifier" and definitions[norm][0]==key
                    else:definitions[norm]=(key,f"id{len(definitions)}")
                collect(item)
        elif isinstance(value,list):
            for item in value:collect(item)
    collect(workflow)
    def map_node(value):
        if isinstance(value,dict):
            result={}
            for k,v in value.items():
                if k in ("UUID","GroupingIdentifier","OutputUUID"):
                    assert isinstance(v,str) and IDENT.fullmatch(v) and v.lower() in definitions
                    kind,ident=definitions[v.lower()]
                    assert kind==("UUID" if k=="OutputUUID" else k)
                    result[k]=ident
                else:result[k]=map_node(v)
            return result
        if isinstance(value,list):return [map_node(x) for x in value]
        return value
    return map_node(workflow)

def exact(a,b):
    if type(a) is not type(b):return False
    if isinstance(a,dict):return a.keys()==b.keys() and all(exact(a[k],b[k]) for k in a)
    if isinstance(a,list):return len(a)==len(b) and all(exact(x,y) for x,y in zip(a,b))
    return a==b

def digest(path):return hashlib.sha256(path.read_bytes()).hexdigest()

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--manual-unsigned",type=Path,required=True)
    ap.add_argument("--gha-unsigned",type=Path,required=True)
    ap.add_argument("--signed",type=Path,required=True)
    ap.add_argument("--output",type=Path,required=True)
    args=ap.parse_args()
    assert not args.output.exists(),"Refusing to overwrite output"
    verified=[]
    with tempfile.TemporaryDirectory() as temp:
        for name,mode in MODES.items():
            fname=name+".shortcut"
            local=args.manual_unsigned/fname
            gha=args.gha_unsigned/fname
            signed=args.signed/fname
            for f in (local,gha,signed):
                assert f.is_file() and 0<f.stat().st_size<4_000_000
            a=plistlib.loads(local.read_bytes())
            b=plistlib.loads(gha.read_bytes())
            validate(a,mode);validate(b,mode)
            # The unsigned files must share build metadata. Compare only randomized IDs.
            assert exact(canonical(a),canonical(b)),f"{name}: GHA/tag normalized workflow differs"
            extracted=Path(temp)/(name+".plist")
            subprocess.run([sys.executable,str(Path(__file__).with_name("verify_signed.py")),str(local),str(signed),str(extracted)],check=True)
            c=plistlib.loads(extracted.read_bytes())
            validate(c,mode)
            expected=dict(a)
            if not exact(expected,c):
                assert expected.get("WFWorkflowClientVersion")=="5114.0.8.3"
                assert c.get("WFWorkflowClientVersion")=="5037.0.17"
                expected["WFWorkflowClientVersion"]="5037.0.17"
                assert expected.pop("WFWorkflowTriggers")==[] and "WFWorkflowTriggers" not in c
            assert exact(expected,c),f"{name}: exact signed workflow type/value mismatch"
            verified.append((signed,fname,digest(signed)))
            print(name,"manual input SHA-256",digest(local),"GHA input SHA-256",digest(gha),"signed SHA-256",verified[-1][2])
    args.output.mkdir(parents=True)
    for source,name,sha in verified:
        dest=args.output/name
        shutil.copyfile(source,dest)
        assert digest(dest)==sha
    (args.output/"SHA256SUMS-ios").write_text("".join(f"{sha}  {name}\n" for _,name,sha in verified),encoding="ascii",newline="\n")
    print("All three signed shortcuts verified; distribution candidates ready")
if __name__=="__main__":main()
