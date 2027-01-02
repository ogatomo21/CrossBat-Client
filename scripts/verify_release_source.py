"""Validate trusted release source before loading or executing any tagged code."""
import argparse
import json
import os
import re
import subprocess
from release_tag import parse

SHA = re.compile(r"[0-9a-f]{40}")
REPO = "ogatomo21/CrossBat-Client"

def api(path):
    return json.loads(subprocess.check_output(
        ["gh", "api", "repos/" + REPO + "/" + path], encoding="utf-8"))

def checked_sha(value):
    if not isinstance(value, str) or not SHA.fullmatch(value):
        raise ValueError("invalid commit SHA")
    return value

def resolve(tag, preview_sha=None, get=api):
    if tag:
        parse(tag)
        ref = get("git/ref/tags/" + tag)["object"]
        if ref["type"] != "tag":
            raise ValueError("annotated signed tag required")
        annotation = get("git/tags/" + checked_sha(ref["sha"]))
        if annotation["tag"] != tag or annotation["object"]["type"] != "commit":
            raise ValueError("unexpected tag annotation")
        if annotation["verification"]["verified"] is not True:
            raise ValueError("GitHub could not verify tag signature")
        sha = checked_sha(annotation["object"]["sha"])
    else:
        sha = checked_sha(preview_sha)
    # Check against an immutable snapshot of the canonical main branch.
    main = checked_sha(get("git/ref/heads/main")["object"]["sha"])
    comparison = get("compare/" + sha + "..." + main)
    if comparison["status"] not in ("ahead", "identical") or comparison["base_commit"]["sha"] != sha:
        raise ValueError("release source is not an ancestor of main")
    return sha

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--tag", default="")
    parser.add_argument("--expected")
    parser.add_argument("--checkout", action="store_true")
    args = parser.parse_args()
    if os.environ.get("GITHUB_REPOSITORY") != REPO:
        raise ValueError("official release workflows require canonical repository")
    event = os.environ.get("GITHUB_EVENT_NAME")
    if event == "workflow_dispatch":
        if os.environ.get("GITHUB_REF") != "refs/heads/main":
            raise ValueError("dispatch official release from main")
    elif event != "release":
        raise ValueError("unsupported release event")
    if not args.tag and event != "workflow_dispatch":
        raise ValueError("preview requires main dispatch")
    sha = resolve(args.tag, os.environ.get("GITHUB_SHA"))
    if args.expected and checked_sha(args.expected) != sha:
        raise ValueError("release source changed")
    if args.checkout:
        subprocess.run(["git", "fetch", "--no-tags", "origin", sha], check=True)
        subprocess.run(["git", "checkout", "--detach", sha], check=True)
        actual = subprocess.check_output(["git", "rev-parse", "HEAD"], encoding="ascii").strip()
        if actual != sha:
            raise ValueError("source checkout mismatch")
    print(sha)

if __name__ == "__main__":
    main()
