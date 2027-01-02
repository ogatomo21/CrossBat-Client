import argparse, re, os, json, subprocess
PLATFORMS=dict(w="windows",a="android",i="ios",m="macos")
def parse(tag):
    m=re.fullmatch(r"v?(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})([waim]?)",tag)
    if not m: raise ValueError("invalid release tag")
    a,b,c=map(int,m.groups()[:3])
    if a>255 or b>255 or (a,b,c)==(0,0,0): raise ValueError("invalid version")
    return (a,b,c),PLATFORMS.get(m[4],"all")
def targets(scope,version=None):
    # v0.1.2 is the Android/Windows push-notification release; no iOS/macOS artifacts.
    if scope=="all" and version==(0,1,2): return {"android","windows"}
    return set(PLATFORMS.values()) if scope=="all" else {scope}
def ensure_newer(tag,releases,selected):
    version,_=parse(tag)
    for r in releases:
        if r["tag_name"]==tag or r.get("draft") or r.get("prerelease"): continue
        try: previous,scope=parse(r["tag_name"])
        except ValueError: continue
        affected=targets(scope,previous)
        if scope=="all":
            names={a.get("name") for a in r.get("assets",[]) if a.get("state")=="uploaded"}
            required={"android":{"CrossBat-Android.apk","SHA256SUMS"},
                      "windows":{"CrossBat-Windows-x64.msi","CrossBat-Windows-x64.zip","SHA256SUMS"},
                      "ios":{"CrossBat.shortcut","CrossBat-Charging.shortcut","CrossBat-Discharging.shortcut","SHA256SUMS-ios"},
                      "macos":{"CrossBat-macOS-arm64.zip","CrossBat-macOS-x86_64.zip","SHA256SUMS-macos"}}
            affected={os for os,assets in required.items() if assets<=names}
        if selected & affected and previous>=version: raise ValueError("version must increase: "+r["tag_name"])
def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("tag")
    ap.add_argument("--channel",choices=("native","ios","macos"),required=True)
    ap.add_argument("--macos-enabled",action="store_true")
    ap.add_argument("--check-existing",action="store_true")
    args=ap.parse_args()
    version,scope=parse(args.tag)
    selected=targets(scope,version)&{"native":{"android","windows"},"ios":{"ios"},"macos":{"macos"}}[args.channel]
    if args.channel=="macos" and not args.macos_enabled: selected=set()
    if args.check_existing and selected:
        out=subprocess.check_output(["gh","api","--paginate","--slurp","repos/"+os.environ["GITHUB_REPOSITORY"]+"/releases?per_page=100"],encoding="utf-8")
        ensure_newer(args.tag,[r for page in json.loads(out) for r in page],selected)
    a,b,c=version
    result={"version":f"{a}.{b}.{c}","android_code":a*1000000+b*1000+c,"selected":str(bool(selected)).lower()}
    result.update({x:str(x in selected).lower() for x in PLATFORMS.values()})
    output="\n".join(f"{k}={v}" for k,v in result.items())+"\n"
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"],"a",encoding="utf-8") as f: f.write(output)
    else: print(output,end="")
if __name__=="__main__": main()
