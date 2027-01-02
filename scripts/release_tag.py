import argparse, re, os, json, subprocess, base64
from pathlib import Path
PLATFORMS=dict(w="windows",a="android",i="ios",m="macos")
def parse(tag):
    m=re.fullmatch(r"v?(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})([waim]?)",tag)
    if not m: raise ValueError("invalid release tag")
    a,b,c=map(int,m.groups()[:3])
    if a>255 or b>255 or (a,b,c)==(0,0,0): raise ValueError("invalid version")
    return (a,b,c),PLATFORMS.get(m[4],"all")
def load_scopes():
    data=json.loads(Path(__file__).with_name("release_scopes.json").read_text(encoding="utf-8"))
    if not isinstance(data,dict): raise ValueError("invalid release scopes")
    return data

def targets(scope, version=None, manifest=None):
    if scope != "all":
        return {scope}
    if version == (0,1,2):
        # Historical Android/Windows push-notification release.
        return {"android","windows"}
    if version in ((0,1,0),(0,1,1)):
        return set(PLATFORMS.values())
    key="v"+".".join(map(str,version))
    data=load_scopes() if manifest is None else manifest
    selected=data.get(key)
    if (not isinstance(selected,list) or len(selected)<2 or
        len(set(selected))!=len(selected) or not set(selected)<=set(PLATFORMS.values())):
        raise ValueError("combined release requires explicit scope: "+key)
    return set(selected)

def verify_scope_manifest(tag, commit):
    version, scope=parse(tag)
    if scope != "all" or version in ((0,1,0),(0,1,1),(0,1,2)):
        return
    if not re.fullmatch(r"[0-9a-f]{40}",commit):
        raise ValueError("invalid source commit")
    raw=subprocess.check_output(["gh","api","repos/"+os.environ["GITHUB_REPOSITORY"]+
        "/contents/scripts/release_scopes.json?ref="+commit],encoding="utf-8")
    item=json.loads(raw)
    if item.get("encoding")!="base64": raise ValueError("missing immutable release scope")
    manifest=json.loads(base64.b64decode(item["content"],validate=False))
    if targets(scope,version,manifest)!=targets(scope,version):
        raise ValueError("source release scope differs from trusted main")

# Historical releases were created before the global reservation rule.
# The exact published releases remain readable; no new tag inherits this exception.
LEGACY_PUBLISHED_TAGS = frozenset({
    "v0.1.0", "v0.1.1", "v0.1.2", "v0.1.3m", "v0.1.4m",
})

def ensure_newer(tag, releases, tags=(), event=None):
    """Reserve the numeric part globally, including incomplete and preview releases."""
    version, _ = parse(tag)
    exact = [r for r in releases if r["tag_name"] == tag]
    # Existing legacy published callbacks may verify their existing artifacts.
    # Drafts and arbitrary/manual attempts to reuse old versions are not exempt.
    if (event == "release" and tag in LEGACY_PUBLISHED_TAGS
            and len(exact) == 1 and not exact[0].get("draft")):
        return
    occupied = {r["tag_name"] for r in releases} | set(tags)
    for name in sorted(occupied - {tag}):
        try:
            previous, _ = parse(name)
        except ValueError:
            continue
        if previous == version:
            raise ValueError("numeric version already reserved: " + name)
        if previous > version:
            raise ValueError("version must increase globally: " + name)

def github_pages(path):
    raw = subprocess.check_output(
        ["gh", "api", "--paginate", "--slurp",
         "repos/" + os.environ["GITHUB_REPOSITORY"] + "/" + path],
        encoding="utf-8",
    )
    return [item for page in json.loads(raw) for item in page]

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("tag")
    ap.add_argument("--channel",choices=("native","ios","macos"),required=True)
    ap.add_argument("--macos-enabled",action="store_true")
    ap.add_argument("--check-existing",action="store_true")
    ap.add_argument("--source-commit")
    args=ap.parse_args()
    version,scope=parse(args.tag)
    if args.source_commit: verify_scope_manifest(args.tag,args.source_commit)
    selected=targets(scope,version)&{"native":{"android","windows"},"ios":{"ios"},"macos":{"macos"}}[args.channel]
    if args.channel=="macos" and not args.macos_enabled: selected=set()
    if args.check_existing and selected:
        releases = github_pages("releases?per_page=100")
        tags = [entry["name"] for entry in github_pages("tags?per_page=100")]
        ensure_newer(args.tag, releases, tags, os.environ.get("GITHUB_EVENT_NAME"))
    a,b,c=version
    result={"version":f"{a}.{b}.{c}","android_code":a*1000000+b*1000+c,"selected":str(bool(selected)).lower()}
    result.update({x:str(x in selected).lower() for x in PLATFORMS.values()})
    output="\n".join(f"{k}={v}" for k,v in result.items())+"\n"
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"],"a",encoding="utf-8") as f: f.write(output)
    else: print(output,end="")
if __name__=="__main__": main()
