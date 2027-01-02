"""Verify pre-populated native releases and refuse partial uploads."""
import hashlib
import json
import os
import subprocess
import sys
import tempfile
from pathlib import Path
from release_tag import parse, targets

def expected_names(tag):
    version, scope = parse(tag)
    selected = targets(scope, version)
    names = set()
    if "android" in selected:
        names.add("CrossBat-Android.apk")
    if "windows" in selected:
        names.update(("CrossBat-Windows-x64.msi", "CrossBat-Windows-x64.zip"))
    return names

def gh(*args):
    return subprocess.check_output(["gh", *args], encoding="utf-8")

def classify(tag, event, r):
    expected = expected_names(tag)
    if not expected:
        return set()
    assert r["tagName"] == tag and not r["isPrerelease"]
    assert r["isDraft"] == (event == "workflow_dispatch")
    if event == "workflow_dispatch":
        assert r["name"] == "CrossBat " + tag
    native = {"CrossBat-Android.apk", "CrossBat-Windows-x64.msi",
              "CrossBat-Windows-x64.zip", "SHA256SUMS"}
    assets = [a["name"] for a in r["assets"] if a["name"] in native]
    if not assets:
        version, scope = parse(tag)
        if event == "release" and scope == "all" and version > (0,1,2):
            raise ValueError("combined release must be fully prepared as a draft")
        return set()
    assert event == "release" and len(assets) == len(set(assets))
    assert set(assets) == expected | {"SHA256SUMS"}, "partial/wrong native assets: refusing overwrite"
    return set(assets)

def verify_files(path, names, metadata):
    def digest(p):
        with p.open("rb") as f:
            return hashlib.file_digest(f, "sha256").hexdigest()
    for name in names:
        p = path / name
        assert p.stat().st_size > 0 and metadata[name]["size"] == p.stat().st_size
        assert metadata[name]["digest"] == "sha256:" + digest(p)
    entries = {}
    for line in (path / "SHA256SUMS").read_text().splitlines():
        sha, name = line.split()
        assert name not in entries and name in names - {"SHA256SUMS"}
        entries[name] = sha
    assert set(entries) == names - {"SHA256SUMS"}
    for name, sha in entries.items():
        assert digest(path / name) == sha

def main(tag,event):
    if not expected_names(tag):
        return
    repo = os.environ["GITHUB_REPOSITORY"]
    r = json.loads(gh("release", "view", tag, "--repo", repo, "--json",
                      "tagName,name,isDraft,isPrerelease,assets"))
    names = classify(tag,event,r)
    if not names:
        return
    with tempfile.TemporaryDirectory() as tmp:
        for name in sorted(names):
            gh("release","download",tag,"--repo",repo,"--pattern",name,"--dir",tmp)
        verify_files(Path(tmp), names, {a["name"]:a for a in r["assets"]})
    with open(os.environ["GITHUB_OUTPUT"],"a",encoding="utf-8") as out:
        out.write("android=false\nwindows=false\n")
    print("Published native assets already complete; verified digests, no rebuild/overwrite")

if __name__ == "__main__":
    main(*sys.argv[1:])
