"""Avoid signing the same frozen TripCanvas release twice."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile


def require(condition, reason):
    if not condition:
        raise RuntimeError(reason)


def identity(path, source, code, builder):
    return dict(sha=source, version_code=code, build_run_id=builder, variant="release",
                aab_sha256=hashlib.sha256(path.read_bytes()).hexdigest())


def read_receipt(repo, source, code, builder):
    with tempfile.TemporaryDirectory() as temp:
        subprocess.run(["gh", "run", "download", str(builder), "-R", repo, "-n",
                        f"tripcanvas-signed-release-{code}", "-D", temp], check=True, stdout=subprocess.DEVNULL)
        files = list(Path(temp).rglob("*.aab"))
        require(len(files) == 1 and files[0].stat().st_size > 0, "Ambiguous or empty AAB")
        actual = identity(files[0], source, code, builder)
        receipt = json.loads(files[0].with_name("receipt.json").read_text())
        require(actual == receipt, f"AAB or receipt mismatch in run {builder}")
        return actual


def select(runs, repo, sha, code, current=None, read=read_receipt):
    verified = {}
    for run in runs:
        if run["display_title"] != f"TripCanvas build v{code}":
            continue
        require(run["head_sha"] == sha and run["head_branch"] == "main" and
                run["path"] == ".github/workflows/play-internal.yml" and
                run["event"] == "workflow_dispatch", "Unexpected builder provenance")
        builder = run["id"]
        if builder == current:
            continue
        if run["status"] != "completed":
            # The builder workflow serializes requests. Later queued builds
            # must never block the first one, or both requests could fail.
            if current and builder > current and run["status"] in ("pending", "queued", "waiting", "requested"):
                continue
            raise RuntimeError("Build already running: " + run["html_url"])
        if run["conclusion"] == "success":
            verified[builder] = read(repo, sha, code, builder)
            print(f"Verified {run['html_url']} {verified[builder]['aab_sha256']}", file=sys.stderr)
    require(len({r["aab_sha256"] for r in verified.values()}) <= 1,
            "Conflicting AAB hashes for identical SHA and version. Do not publish.")
    return verified


def main(mode):
    repo = os.environ["GITHUB_REPOSITORY"]
    sha, code = os.environ["GITHUB_SHA"], os.environ["VERSION_CODE"]
    require(re.fullmatch(r"[1-9][0-9]{0,9}", code), "Invalid release version")
    builder = int(os.environ["GITHUB_RUN_ID"])
    if mode == "record":
        path = Path("app/build/outputs/bundle/release/app-release.aab")
        path.with_name("receipt.json").write_text(json.dumps(identity(path, sha, code, builder)))
        return
    endpoint = (f"repos/{repo}/actions/workflows/play-internal.yml/runs?head_sha={sha}"
                "&branch=main&event=workflow_dispatch&per_page=100")
    runs = json.loads(subprocess.check_output(["gh", "api", endpoint], text=True))
    require(len(runs["workflow_runs"]) == runs["total_count"], "Incomplete build history")
    verified = select(runs["workflow_runs"], repo, sha, code, builder if mode == "guard" else None)
    if mode == "approve":
        chosen = verified.get(int(os.environ["BUILD_RUN_ID"]))
        require(chosen and chosen["aab_sha256"] == os.environ["AAB_SHA256"].lower(),
                "Approved build does not match the verified receipt")
    elif mode == "guard":
        require(not verified, "Verified build already exists. Reuse the link above.")
        require(os.environ["GITHUB_RUN_ATTEMPT"] == "1", "Use a new checked request for failed builds")
    elif mode == "select":
        if verified:
            chosen = verified[min(verified)]
            Path("selected-receipt.json").write_text(json.dumps(chosen))
            print(chosen["build_run_id"])
    else:
        raise RuntimeError("Unknown build operation")


if __name__ == "__main__":
    main(sys.argv[1])
