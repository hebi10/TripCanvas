"""Prevent a second signed build. Never promote or trust a prior artifact here."""
import json
import os
import re
import subprocess

REPO = "hebi10/TripCanvas"


def pages(path, field):
    result = subprocess.run(["gh", "api", "--paginate", "--slurp", "repos/" + REPO + path],
                            capture_output=True, check=True, text=True, timeout=90)
    data = json.loads(result.stdout)
    items = [item for page in data for item in page[field]]
    if not data or len(items) != data[0]["total_count"]:
        raise ValueError("Incomplete build inventory")
    return items


def previous_build(sha, version, current, fetch=pages):
    if not re.fullmatch("[a-f0-9]{40}", sha) or not re.fullmatch("[1-9][0-9]{0,9}", version):
        raise ValueError("Invalid build identity")
    name = "tripcanvas-signed-release-" + version
    runs = fetch("/actions/workflows/play-internal.yml/runs?branch=main&event=workflow_dispatch"
                 "&head_sha=" + sha + "&status=success&per_page=100", "workflow_runs")
    for run in sorted(runs, key=lambda row: row["id"], reverse=True):
        if (run["id"] == current or run["event"] != "workflow_dispatch"
                or run["head_sha"] != sha or run["head_branch"] != "main"
                or run["path"] != ".github/workflows/play-internal.yml"
                or run["conclusion"] != "success" or run["status"] != "completed"
                or run["head_repository"]["full_name"] != REPO):
            continue
        artifacts = fetch(f'/actions/runs/{run["id"]}/artifacts?per_page=100', "artifacts")
        if any(a["name"] == name and a["expired"] is False and a["size_in_bytes"] > 0
               for a in artifacts):
            return run["id"]
    return None


if __name__ == "__main__":
    env = os.environ
    prior = previous_build(env["GITHUB_SHA"], env["VERSION_CODE"], int(env["GITHUB_RUN_ID"]))
    if prior:
        url = f"https://github.com/{REPO}/actions/runs/{prior}"
        if env.get("REPLACE_BUILD_ID") != str(prior):
            raise SystemExit(f"Existing signed build: {url}. Verify batch, digest and certificate "
                             "before any separately approved use. No new build was requested. "
                             "To deliberately rebuild, specify this run ID in replace_build_id.")
        print("Explicit replacement of build", prior, "requested. All release checks still apply.")
    elif env.get("REPLACE_BUILD_ID"):
        raise SystemExit("Replacement target no longer matches the latest available build")
